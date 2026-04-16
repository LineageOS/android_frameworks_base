/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.animation

import android.content.ComponentName
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * A long-lived coordinator for a logical transition.
 *
 * This class manages a set of [TransitionSource] UI components that correspond to the same logical
 * target. Its primary role is to resolve the "best" active [TransitionSource] from its set when an
 * animation is requested.
 *
 * This object is designed to be long-lived (e.g., held in a ViewModel or Interactor) to survive
 * configuration changes, while the [TransitionSource]s it manages are short-lived and tied to the
 * View/Composable lifecycle.
 */
class Expandable(
    // TODO(b/412899675) remove this once flag rolls out.
    transitionSources: Set<TransitionSource> = setOf()
) {
    // This is accessed during composition, which could create race conditions with snapshot
    // creation, so it needs to be a flow.
    private val _transitionSources = MutableStateFlow(transitionSources)
    val transitionSources = _transitionSources.asStateFlow()

    // Hide the source if the associated launch is visible.
    private var isSourceVisible: Boolean = true
    private var shouldBeInvisibleForAnimation by mutableStateOf(false)
    private var shouldBePresentForAnimation by mutableStateOf(false)

    constructor(transitionSource: TransitionSource) : this(setOf(transitionSource))

    private fun setTransitionSources(sources: Set<TransitionSource>) {
        if (_transitionSources.value == sources) return
        // Make a copy to ensure that the flow emits, in case the updated set is the same object
        // as the previous with different elements inside.
        _transitionSources.value = sources.toSet()
    }

    private fun updateSourceVisibility(sourceVisible: Boolean) {
        isSourceVisible = sourceVisible
        transitionSources.value.forEach { source -> source.isSourceVisible = sourceVisible }
    }

    /**
     * Controls whether the source of this expandable should be visible, based on the [default]
     * value requested by the user and the internal animation override. The latter is backed by a
     * [MutableState], so this function can be used by Compose if needed.
     */
    fun shouldBeVisible(default: Boolean): Boolean {
        return if (SharedContainerTransitionAnimator.isEnabled()) {
            !shouldBeInvisibleForAnimation && default
        } else {
            default
        }
    }

    /**
     * Controls whether the source of this expandable should be present, based on the [default]
     * value requested by the user and the internal animation override. The latter is backed by a
     * [MutableState], so this function can be used by Compose if needed.
     */
    fun shouldBePresent(default: Boolean): Boolean {
        return if (SharedContainerTransitionAnimator.isEnabled()) {
            shouldBePresentForAnimation || default
        } else {
            default
        }
    }

    /**
     * Registers a [TransitionSource] with this coordinator. This should be called when the source
     * UI component becomes active (e.g., attached to window, composed, placed).
     *
     * @param source The [TransitionSource] to add.
     */
    fun addSource(source: TransitionSource) {
        source.isSourceVisible = isSourceVisible
        source.onSourceVisibilityChanged = this::updateSourceVisibility
        setTransitionSources(transitionSources.value + source)
    }

    /**
     * Unregisters a [TransitionSource] from this coordinator. This should be called when the source
     * UI component becomes inactive (e.g., detached from window, disposed, unplaced) to prevent
     * memory leaks.
     *
     * @param source The [TransitionSource] to remove.
     */
    fun removeSource(source: TransitionSource) {
        setTransitionSources(transitionSources.value - source)
    }

    private fun requiredTransitionSource(): TransitionSource? {
        val source = transitionSources.value.firstOrNull()

        // Assuming one 'transitionSource' is always available when dynamic resolution is off
        if (!TransitionAnimator.dynamicTargetResolutionEnabled() && source == null) {
            throw IllegalStateException(
                "No TransitionSource found with dynamicTargetResolution flag disabled"
            )
        }
        return source
    }

    /**
     * Create a [DialogTransitionAnimator.Controller] that can be used to expand this [Expandable]
     * into a Dialog, or return `null` if this [Expandable] should not be animated (e.g. if it is
     * currently not attached or visible).
     */
    fun dialogTransitionController(cuj: DialogCuj? = null): DialogTransitionAnimator.Controller? {
        val controller = requiredTransitionSource()?.dialogTransitionController(cuj) ?: return null
        return object : DialogTransitionAnimator.Controller by controller {
            override val dialogIdentity: Any
                get() = this@Expandable
        }
    }

    fun activityTransitionController(
        launchCujType: Int? = null
    ): ActivityTransitionAnimator.Controller? {
        return activityTransitionController(
            launchCujType,
            cookie = null,
            component = null,
            returnCujType = null,
            isEphemeral = true,
        )
    }

    /**
     * Create an [ActivityTransitionAnimator.Controller] that can be used to expand this
     * [Expandable] into an Activity, or return `null` if this [Expandable] should not be animated
     * (e.g. if it is currently not attached or visible).
     *
     * @param launchCujType The CUJ type from the [com.android.internal.jank.InteractionJankMonitor]
     *   associated to the launch that will use this controller.
     * @param cookie The unique cookie associated with the launch that will use this controller.
     *   This is required iff a return animation should be included.
     * @param component The name of the activity that will be launched by this controller. This is
     *   required for long-lived registrations only.
     * @param returnCujType The CUJ type from the [com.android.internal.jank.InteractionJankMonitor]
     *   associated to the return animation that will use this controller.
     */
    fun activityTransitionController(
        launchCujType: Int? = null,
        cookie: ActivityTransitionAnimator.TransitionCookie? = null,
        component: ComponentName? = null,
        returnCujType: Int? = null,
        isEphemeral: Boolean = true,
    ): ActivityTransitionAnimator.Controller? {
        return requiredTransitionSource()
            ?.activityTransitionController(
                launchCujType,
                cookie,
                component,
                returnCujType,
                isEphemeral,
            )
    }

    /**
     * Create a [SharedContainerTransitionAnimator.Controller] that can be used to expand this
     * [Expandable] into another or another into this one, or return `null` if this [Expandable]
     * should not be animated (e.g. if it is currently not attached or visible).
     */
    suspend fun containerTransitionController(
        isTarget: Boolean
    ): SharedContainerTransitionAnimator.Controller? {
        SharedContainerTransitionAnimator.assertEnabled()

        if (isTarget) shouldBeInvisibleForAnimation = true
        shouldBePresentForAnimation = true

        val source = transitionSources.first { it.isNotEmpty() }.first()
        return source.containerTransitionController()?.let { containerController ->
            object : SharedContainerTransitionAnimator.Controller by containerController {
                override fun createTransitionController(): TransitionAnimator.Controller {
                    val delegate = containerController.createTransitionController()
                    return object : TransitionAnimator.Controller by delegate {
                        override fun onTransitionAnimationStart(isExpandingFullyAbove: Boolean) {
                            delegate.onTransitionAnimationStart(isExpandingFullyAbove)
                            if (isTarget) shouldBeInvisibleForAnimation = false
                        }

                        override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
                            delegate.onTransitionAnimationEnd(isExpandingFullyAbove)
                            shouldBePresentForAnimation = false
                        }
                    }
                }
            }
        }
    }

    companion object {

        @JvmStatic
        fun fromView(view: View): Expandable {
            val transitionSource = TransitionSource.fromView(view)
            // TODO(b/412899675): make the addition lifecycle aware
            val expandable = Expandable(transitionSource)
            return expandable
        }
    }
}
