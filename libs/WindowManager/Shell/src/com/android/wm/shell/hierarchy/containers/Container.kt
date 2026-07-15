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
package com.android.wm.shell.hierarchy.containers

import android.content.res.Configuration
import android.graphics.RectF
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowContainerToken
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.NO_OP_PRESENTATION_STATE
import com.android.wm.shell.hierarchy.modes.PresentationState
import com.android.wm.shell.hierarchy.properties.ActivityContainerProperties
import com.android.wm.shell.hierarchy.properties.ContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayAreaContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.RootContainerProperties
import com.android.wm.shell.hierarchy.properties.SurfaceProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.android.wm.shell.hierarchy.properties.WallpaperContainerProperties
import com.android.wm.shell.hierarchy.utils.HierarchyDebugUtils.Companion.tokenToString
import com.android.wm.shell.hierarchy.utils.HierarchyUtils
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES

val NULL_SURFACE = SurfaceControl()

/** A container in the ContainerHierarchy. */
open class Container(
    // A stable, unique identifier for this container in the hierarchy
    val token: WindowContainerToken = WindowContainerToken.createProxy(":container"),
    // Properties associated with this container (can be overridden for specific container types)
    val props: ContainerProperties = ContainerProperties(),
    // Overridden debug name for this container
    name: String? = null,
) {
    // A debug name for this container
    var name = "${name ?: props.getTypeName()} ${tokenToString(token)}"

    // The actual SurfaceControl for this container. For containers that have corresponding WM
    // containers, then this leash is provided by WM via transitions and must be copied (transition
    // leashes are released after use). Otherwise the creator of the shell-only container is
    // responsible for managing this surface.
    var leash = NULL_SURFACE
        get() {
            return field
        }

    // Properties which affect the SurfaceControl (leash) for this container
    val surface: SurfaceProperties = SurfaceProperties(this)

    // An associated mode for this container
    var mode: Mode? = null
        set(value) {
            if (field == value) {
                // Same mode, no need to update
                return
            }
            field = value
        }

    // Associated state for this container, set this to `null` to restore to the default state for
    // the associated mode. Unlike modes, descendant containers are not considered to be in the
    // state of its parents.
    var state: PresentationState? = null
        set(value) {
            // Notify the caller if they are trying to set the state to the mode's default
            val mode = associatedModeOrNull()
            val modeState = mode?.getDefaultState() ?: NO_OP_PRESENTATION_STATE
            if (value == NO_OP_PRESENTATION_STATE || value == modeState) {
                throw IllegalArgumentException("Caller should set state to null to get the default")
            }
            field = value
        }
        get() {
            // Return the explicitly set state...
            if (field != null) {
                return field
            }
            // or the mode's default if it is set (NO_OP -> null)
            val mode = associatedModeOrNull()
            val defaultState = mode?.getDefaultState() ?: NO_OP_PRESENTATION_STATE
            return if (defaultState != NO_OP_PRESENTATION_STATE) defaultState else null
        }

    // The parent of this container in the hierarchy
    var parent: Container? = null
        set(value) {
            if (field == value) {
                // Same parent, don't reorder
                return
            }
            // Remove this container from the old parent
            field?.children?.remove(this)
            field = value
            // Add this container to the new parent
            field?.children?.add(this)
        }

    // The children of this container in the hierarchy. The last index is top-most.
    val children = mutableListOf<Container>()

    // Describes a container that exists during a transition, but is not organized and will be
    // removed from the hierarchy once the transition is completed. Modes associated with
    // containers in the hierarchy are not notified of temporary containers when they are added
    // and removed from the hierarchy (but can query the hierarchy as necessary)
    var isTemporaryAnimatingContainer = false

    /**
     * Reorders a child of the container to the top or bottom of the list, accounting for whether it
     * is always-on-top or not. This also reorders ancestors accordingly as well.
     */
    fun reorderChild(child: Container, toTop: Boolean) {
        if (child.parent != this) {
            throw IllegalArgumentException("Reorder failed, not a child={$child.token}")
        }
        val prevChildIdx = children.indexOf(child)
        children.remove(child)
        if (toTop) {
            if (child.props.alwaysOnTop) {
                // Add to the "top" of the always-on-top containers
                children.add(child)
            } else {
                // Add to the "top" of the non-always-to-top containers
                val firstAlwaysOnTopIndex = children.indexOfFirst { it.props.alwaysOnTop }
                if (firstAlwaysOnTopIndex != -1) {
                    children.add(firstAlwaysOnTopIndex, child)
                } else {
                    children.add(child)
                }
            }
        } else {
            if (child.props.alwaysOnTop) {
                // Add to the "bottom" of the always-on-top containers
                val firstAlwaysOnTopIndex = children.indexOfFirst { it.props.alwaysOnTop }
                if (firstAlwaysOnTopIndex != -1) {
                    children.add(firstAlwaysOnTopIndex, child)
                } else {
                    children.add(child)
                }
            } else {
                // Add to the "bottom" of the non-always-to-top containers
                children.add(0, child)
            }
        }
        val curChildIndex = children.indexOf(child)
        if (curChildIndex != prevChildIdx) {
            ProtoLog.v(
                WM_SHELL_MODES,
                "Moving %s (alwaysOnTop=%b) to index %d",
                child.name,
                child.props.alwaysOnTop,
                curChildIndex,
            )
        }
        // Reorder ancestors
        parent?.reorderChild(this, toTop)
    }

    /**
     * Updates internal properties given a Transition Change. The container may not yet have been
     * added to the hierarchy, so the root of the hierarchy is provided to help resolve the
     * container's parent.
     *
     * This is always called from top-down hierarchical order (ie. for a transition including
     * changes for both parents and children, the parents will be updated before the children).
     */
    fun updateFromWindowChange(root: Container, change: TransitionInfo.Change) {
        val wasAlwaysOnTop = props.alwaysOnTop
        props.updateFromWindowChange(change)

        // Only update the parent after the other properties have been updated since those
        // properties affect how the parent is resolved
        parent =
            HierarchyUtils.resolveParentForContainer(root, this, change.parent, change.endDisplayId)

        // Update the position of the child in the parent given the change
        val moveToFront =
            (change.mode == WindowManager.TRANSIT_TO_FRONT) ||
                (change.flags and TransitionInfo.FLAG_MOVED_TO_TOP) != 0
                // The transitions that affect always-on-top are not always OPEN or TO_TOP/FRONT
                || (!wasAlwaysOnTop && props.alwaysOnTop)
        val moveToBack = (change.mode == WindowManager.TRANSIT_TO_BACK)
        if (parent != null && (moveToFront || moveToBack)) {
            // Only reorder the child in the parent if necessary
            parent?.reorderChild(this, moveToFront)
        }

        updateSurfaceFromPropertyChanges()
        // Update the leash, we make a copy otherwise the transition system will release the surface
        // after the transition plays
        // TODO: Still need to clean up the last copy when the container is no longer used
        leash.release()
        leash = SurfaceControl(change.leash, "Container.updateFromWindowChange")

        // Update shell-only container's configurations as necessary
        for (child in children) {
            child.updateConfigurationFromParentIfNeeded(props.config)
        }
    }

    /**
     * This should be called after the properties have been updated, and is only needed if a
     * container is updating properties outside of a transition.
     */
    protected fun updateSurfaceFromPropertyChanges() {
        val parentBounds = parent?.props?.bounds ?: RectF()
        // Update the surface with any changes from the properties
        val relBounds = RectF(props.bounds)
        relBounds.offset(-parentBounds.left, -parentBounds.top)
        surface.updateReferenceFrame(relBounds)
    }

    /**
     * Called when the parent's properties change. This is primarily for shell-only containers that
     * are dependent on the configuration of other WM containers in the hierarchy.
     */
    protected open fun updateConfigurationFromParentIfNeeded(parentConfig: Configuration) {
        // No-op
    }

    /**
     * Returns a list of containers in top-down breadth-first traversal order. Includes the provided
     * root container.
     */
    fun toList(predicate: ((Container) -> Boolean)? = null): List<Container> {
        var index = 0
        val containerList = mutableListOf<Container>(this)
        while (index < containerList.size) {
            val container = containerList[index]
            containerList.addAll(container.children)
            index++
        }
        if (predicate != null) {
            containerList.retainAll(predicate)
        }
        return containerList
    }

    /** Returns the associated mode if present. */
    fun associatedModeOrNull(): Mode? {
        return findParent(Container::hasMode)?.mode
    }

    /**
     * Returns the first [Container] that passes the predicate going from the node to the root,
     * `null` otherwise.
     */
    fun findParent(predicate: (Container) -> Boolean): Container? {
        var container: Container? = this
        while (container != null) {
            if (predicate(container)) {
                return container
            }
            container = container.parent
        }
        return null
    }

    /**
     * Returns the first [Container] that passes the predicate using a BFS search, `null` otherwise.
     */
    fun findContainer(predicate: (Container) -> Boolean): Container? {
        var index = 0
        val containers = mutableListOf(this)
        while (index < containers.size) {
            val candidate = containers[index]
            if (predicate(candidate)) {
                return candidate
            }
            containers.addAll(candidate.children)
            index++
        }
        return null
    }

    override fun toString(): String {
        return name
    }

    //
    // Convenience methods
    //

    /** Convenience method to return a typed subclass of the container's properties. */
    inline fun <reified T : ContainerProperties> props(): T {
        return props as T
    }

    /** Returns whether this container has a mode. */
    fun hasMode() = mode != null

    /** Returns whether this is a root container. */
    fun isRoot() = props is RootContainerProperties

    /** Returns root props. */
    fun rootProps() = props as RootContainerProperties

    /** Returns whether this is a display container. */
    fun isDisplay() = props is DisplayContainerProperties

    /** Returns display props. */
    fun displayProps() = props as DisplayContainerProperties

    /** Returns whether this is a display area container. */
    fun isDisplayArea() = props is DisplayAreaContainerProperties

    /** Returns display area props. */
    fun displayAreaProps() = props as DisplayAreaContainerProperties

    /** Returns whether this is a task container. */
    fun isTask() = props is TaskContainerProperties

    /** Returns task props. */
    fun taskProps() = props as TaskContainerProperties

    /** Returns whether this is an activity container. */
    fun isActivity() = props is ActivityContainerProperties

    /** Returns activity props. */
    fun activityProps() = props as ActivityContainerProperties

    /** Returns whether this is a wallpaper container. */
    fun isWallpaper() = props is WallpaperContainerProperties

    /** Returns wallpaper props. */
    fun wallpaperProps() = props as WallpaperContainerProperties

    /** Returns whether this is a view overlay container. */
    fun isViewOverlay() = this is ViewOverlayContainer

    companion object {
        fun byToken(token: WindowContainerToken): (Container) -> Boolean {
            return { container -> container.token == token }
        }

        fun byDisplayId(displayId: Int): (Container) -> Boolean {
            return { container ->
                container.isDisplay() && container.displayProps().displayId == displayId
            }
        }

        fun byTaskId(taskId: Int): (Container) -> Boolean {
            return { container -> container.isTask() && container.taskProps().taskId == taskId }
        }
    }
}
