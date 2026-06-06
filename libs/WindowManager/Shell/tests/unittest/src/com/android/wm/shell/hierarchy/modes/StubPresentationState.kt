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

import android.window.WindowAnimationState
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.transition.AnimationPlan

class StubPresentationState(private val name: String) : PresentationState {
    val enteringContainers = mutableListOf<Container>()
    val leavingContainers = mutableListOf<Container>()
    val removedContainers = mutableListOf<Container>()
    val changedContainers = mutableListOf<Container>()

    val detachedContainers = mutableListOf<Container>()
    val transitionEnteringContainers = mutableListOf<Container>()
    val transitionChangedContainers = mutableListOf<Container>()

    val displaysAdded = mutableListOf<Container>()
    val displaysRemoved = mutableListOf<Container>()

    override fun getId(): String = "StubPresentationState_$name"

    override fun onContainersChanged(
        enteringContainers: List<Container>,
        changedContainers: List<Container>
    ) {
        this.enteringContainers.addAll(enteringContainers)
        this.changedContainers.addAll(changedContainers)
    }

    override fun onContainersRemoved(
        leavingContainers: List<Container>,
        removedContainers: List<Container>
    ) {
        this.leavingContainers.addAll(leavingContainers)
        this.removedContainers.addAll(removedContainers)
    }

    override fun detachForTransition(container: Container): WindowAnimationState {
        detachedContainers.add(container)
        return NO_ANIMATION_STATE
    }

    override fun planTransition(
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
        animationPlan: AnimationPlan
    ) {
        this.transitionEnteringContainers.addAll(enteringContainers)
        this.transitionChangedContainers.addAll(changedContainers)
    }

    override fun onDisplayAdded(display: Container) {
        displaysAdded.add(display)
    }

    override fun onDisplayRemoved(display: Container) {
        displaysRemoved.add(display)
    }

    fun clear() {
        enteringContainers.clear()
        leavingContainers.clear()
        removedContainers.clear()
        changedContainers.clear()
        detachedContainers.clear()
        transitionEnteringContainers.clear()
        transitionChangedContainers.clear()
        displaysAdded.clear()
        displaysRemoved.clear()
    }
}
