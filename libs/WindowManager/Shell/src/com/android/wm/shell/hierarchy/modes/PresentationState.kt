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
package com.android.wm.shell.hierarchy.modes

import android.window.TransitionInfo
import android.window.WindowAnimationState
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.transition.AnimationPlan

val NO_ANIMATION_STATE = WindowAnimationState()

/**
 * A presentation state that affects the layout of container surfaces & behavior of containers in
 * this state.
 *
 * States can target any subset of containers in the hierarchy, whether it's the default state which
 * mirrors the mode's containers, or global states that affect all visible containers across various
 * modes.
 */
interface PresentationState {

    //
    // Hierarchy Updates
    //

    /**
     * A hook into new displays being added, to create any static containers for this state (only if
     * necessary).
     */
    fun onDisplayAdded(display: Container) {}

    /**
     * A hook into displays being removed, to clean up any static containers previously added in
     * `onDisplayAdded()`.
     */
    fun onDisplayRemoved(display: Container) {}

    //
    // Handling updates
    //

    /**
     * Callback when the given containers are entering this state or have changed.
     *
     * This state should update any layout or internal states tracking of the containers.
     *
     * This is always called AFTER `Mode.containersChanged()` to ensure that default states can
     * reference internal state from the mode.
     *
     * @param enteringContainers The set of containers that are newly added to this state. These
     *   containers may belong to disjoint parts of the hierarchy.
     * @param changedContainers The set of containers that were pre-existing in this state that have
     *   changes. These containers may belong to disjoint parts of the hierarchy.
     */
    fun onContainersChanged(
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
    ) {}

    /**
     * Callback when the given containers are leaving this state.
     *
     * This state should update any layout or internal states tracking of the containers.
     *
     * This is always called BEFORE `Mode.containersRemoved()` to ensure that default states can
     * still reference internal state from the mode.
     *
     * @param leavingContainers The set of containers that are leaving this state (either to move to
     *   a different state, or removed from the hierarchy entirely. These containers may belong to
     *   disjoint parts of the hierarchy.
     * @param removedContainers The subset of `leavingContainers` containers that were removed from
     *   the hierarchy entirely.
     */
    fun onContainersRemoved(
        leavingContainers: List<Container>,
        removedContainers: List<Container>,
    ) {}

    //
    // Transitions
    //

    /**
     * Requests this state to detach the given container (report to the transition system the
     * current animation properties of the surface so that the next transition knows where to
     * animate from).
     *
     * This is always called BEFORE `onContainersChanged()` or `onContainersRemoved()` to ensure
     * that default states can still reference internal state to compute the animation state.
     */
    fun detachForTransition(container: Container): WindowAnimationState {
        return NO_ANIMATION_STATE
    }

    /**
     * Requests this state to set desired animations for the containers in the transition whose
     * surfaces are managed by this state. If this state does not set an animation for the container
     * in the plan, it will fall through to the default animations provided by subsequent transition
     * planners.
     *
     * Leaving containers are currently not notified as their animations should either be played by
     * the target state they are entering, or by the default transition system. States can override
     * the latter behavior by registering their own transition planners.
     */
    fun planTransition(
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
        animationPlan: AnimationPlan,
    ) {}

    //
    // Misc
    //

    /**
     * Returns an identifier that can be used to resolve the state directly if needed (ie. from
     * shell commands)
     */
    fun getId(): String {
        return this::class.simpleName!!
    }

    //
    // Contexts
    //

    /**
     * Additional data which is necessary when resolving how to move another task to be associated
     * with a state. This can be extended by having per-state types with additional info, but the
     * state must validate the request type before using it.
     */
    class EnterStateParams(
        // The display this request is associated with
        val displayId: Int,
        // The tasks this request is associated with
        val tasks: List<Container>,
        // The transition info this request is associated with
        val info: TransitionInfo? = null,
    )

    /** Additional data which is necessary when resolving how to exit this transient state. */
    class ExitStateParams(
        // The display this request is associated with
        val displayId: Int,
        // The transition info this request is associated with
        val info: TransitionInfo? = null,
    )
}
