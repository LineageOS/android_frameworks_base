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

package com.android.systemui.animation

import android.graphics.PointF
import android.graphics.Rect
import android.util.Log
import android.view.View
import android.view.ViewGroup
import com.android.systemui.Flags
import java.util.concurrent.Executor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TAG = "SharedContainerTransitionAnimator"

/**
 * A class that allows two elements (views or composables) to animate to and from each other, both
 * within the same window and across different windows.
 *
 * @see runAnimation
 */
class SharedContainerTransitionAnimator
@JvmOverloads
constructor(
    private val mainExecutor: Executor,
    private val mainContext: CoroutineContext,
    private val transitionAnimator: TransitionAnimator =
        TransitionAnimator(mainExecutor, TIMINGS, INTERPOLATORS),
) {
    companion object {
        private const val TRANSITION_TIMEOUT_MS = 100L

        private val TIMINGS = ActivityTransitionAnimator.TIMINGS

        // Use the same interpolator for X and Y axis to support elements of all sizes and shapes.
        private val INTERPOLATORS =
            ActivityTransitionAnimator.INTERPOLATORS.copy(
                positionXInterpolator =
                    ActivityTransitionAnimator.INTERPOLATORS.positionInterpolator
            )

        private val SPRING_PARAMS =
            TransitionAnimator.SpringParams(
                centerXStiffness = 250f,
                centerXDampingRatio = 0.7f,
                centerYStiffness = 250f,
                centerYDampingRatio = 0.7f,
                scaleStiffness = 250f,
                scaleDampingRatio = 0.7f,
            )

        fun assertEnabled() {
            check(isEnabled()) {
                "Attempted to use SharedContainerTransitionAnimator, but the flag is disabled"
            }
        }

        fun isEnabled() = Flags.animationLibrarySharedContainer()
    }

    /**
     * A controller that takes care of applying the requested animation to its source, which is
     * either the origin or the target of the transition.
     */
    interface Controller : WindowSyncTransitionController {
        /**
         * The container in which the controller's source lives. Out of the two controllers involved
         * in a transition, the larger container will be selected to get the overlay in which the
         * animation is run.
         */
        val transitionContainer: ViewGroup

        /**
         * The color used for the scrim shown while fading out the origin content and fading in the
         * target content. The value from the target controller is the one used for each animation.
         */
        val backgroundColor: Int

        /**
         * Creates the [TransitionAnimator.Controller] that will be called to animate the source
         * controlled by this [Controller] during the shared container animation.
         *
         * At the end of this animation, the source should *not* be visible anymore if it is the
         * origin. Conversely, the source should be visible at the end but not at the beginning if
         * it is the target.
         */
        fun createTransitionController(): TransitionAnimator.Controller
    }

    /**
     * Java-friendly utility to call the suspend function [runAnimation].
     *
     * Usage:
     * ```
     * mJavaAdapter.runSuspend(
     *          mSharedContainerTransitionAnimator.createRunAnimationTask(
     *                  /* fromExpandable */,
     *                  /* toExpandable */,
     *                  () -> /* things to do onStart */,
     *                  () -> /* things to do onEnd */),
     *          ...)
     * ```
     */
    @JvmOverloads
    fun createRunAnimationTask(
        from: Expandable,
        to: Expandable,
        onStart: Runnable? = null,
        onEnd: Runnable? = null,
    ): suspend () -> Unit {
        return { runAnimation(from, to, onStart = { onStart?.run() }, onEnd = { onEnd?.run() }) }
    }

    /**
     * Runs a shared container animation from an origin (whose controller is provided by [from]) to
     * a target (whose controller is provided by [to]).
     *
     * The function suspends until the animation completes successfully or an error is encountered.
     * If the latter happens and the animation is cancelled, the caller must make sure that the
     * intended steady state is applied.
     *
     * [onStart] and [onEnd] are executed on the first and last frame of the animation, but ONLY if
     * the animation runs correctly. These methods can be used to perform any extra work that needs
     * to be synchronized with the start or end of the animation by the caller, independently of the
     * animation controllers.
     *
     * @throws [IllegalStateException] if the controllers fail to be created or the windows involved
     *   in the requested animation are incompatible.
     * @throws [TimeoutCancellationException] if the animation is not started in time.
     */
    suspend fun runAnimation(
        from: Expandable,
        to: Expandable,
        onStart: (() -> Unit)? = null,
        onEnd: (() -> Unit)? = null,
    ) {
        assertEnabled()

        if (TransitionAnimator.DEBUG) {
            Log.d(TAG, "startAnimation(from=$from, to=$to")
        }

        withContext(mainContext) {
            val (originController, targetController) =
                withTimeout(TRANSITION_TIMEOUT_MS) {
                    return@withTimeout Pair(
                        from.containerTransitionController(isTarget = false),
                        to.containerTransitionController(isTarget = true),
                    )
                }

            if (originController == null || targetController == null) {
                throw IllegalStateException(
                    "At least one of the controllers could not be created " +
                        "(from=$originController, to=$targetController)"
                )
            }

            val (containerToMove, transitionRoot) =
                resolveAnimationRoot(originController, targetController)

            if (transitionRoot == null) throw IllegalStateException("No valid transition root")

            val animationEndCompletable = CompletableDeferred<Unit>()
            val targetControllerWithListeners =
                wrapController(
                    targetController,
                    onStart = { onStart?.invoke() },
                    onEnd = {
                        animationEndCompletable.complete(Unit)
                        onEnd?.invoke()
                    },
                )

            originController.startDrawingInOverlayOf(transitionRoot)
            targetControllerWithListeners.startDrawingInOverlayOf(transitionRoot)

            if (containerToMove != originController.transitionContainer) {
                startAnimation(
                    originController,
                    targetControllerWithListeners,
                    transitionRoot,
                    syncOnEnd = containerToMove == targetControllerWithListeners.transitionContainer,
                )
            } else {
                // Synchronization is only necessary if the origin container needs to be moved to
                // the target's window in order to avoid flickers of the origin element, which is
                // the only one visible at this time.
                synchronizeNextDraw(
                    containerToMove.viewRootImpl?.view,
                    transitionRoot,
                    then = {
                        startAnimation(
                            originController,
                            targetControllerWithListeners,
                            transitionRoot,
                        )
                    },
                )
            }

            // Wait for the animation to end before returning.
            animationEndCompletable.await()
        }
    }

    /**
     * Decides which of the windows in which the sources of two controllers live should be used as
     * the transition root, and which animation container should be moved.
     *
     * There are 3 possible scenarios:
     * 1. Both elements are in the same window. The container to be moved will be `null`, and the
     *    transition root will be the common root view.
     * 2. The elements are in different windows, and one of the two windows fully contains the
     *    other. The container to be moved will be the one in the smaller window, and the transition
     *    root will be the root view of the larger one.
     * 3. The elements are in different windows, and the two windows do not fully overlap. Both the
     *    container to be moved and the transition root will be `null`, and the animation should be
     *    canceled.
     *
     * @return A [Pair] containing the [ViewGroup] to move and the transition root as the first and
     *   second element respectively.
     */
    private fun resolveAnimationRoot(
        originController: Controller,
        targetController: Controller,
    ): Pair<ViewGroup?, ViewGroup?> {
        val fromRootView = originController.transitionContainer.viewRootImpl.view
        val toRootView = targetController.transitionContainer.viewRootImpl.view
        if (fromRootView == toRootView) {
            if (TransitionAnimator.DEBUG) {
                Log.d(TAG, "resolveAnimationRoot: sources are in the same window")
            }

            return Pair(null, originController.transitionContainer)
        }

        val fromRootViewBounds = getBoundsOnScreen(fromRootView)
        val toRootViewBounds = getBoundsOnScreen(toRootView)
        return if (fromRootViewBounds.contains(toRootViewBounds)) {
            if (TransitionAnimator.DEBUG) {
                Log.d(TAG, "resolveAnimationRoot: origin window contains target window")
            }

            Pair(targetController.transitionContainer, originController.transitionContainer)
        } else if (toRootViewBounds.contains(fromRootViewBounds)) {
            if (TransitionAnimator.DEBUG) {
                Log.d(TAG, "resolveAnimationRoot: target window contains origin window")
            }

            Pair(originController.transitionContainer, targetController.transitionContainer)
        } else {
            Log.w(TAG, "resolveAnimationRoot: neither window fully overlaps the other")
            return Pair(null, null)
        }
    }

    private fun getBoundsOnScreen(view: View): Rect {
        return Rect().apply { view.getBoundsOnScreen(this) }
    }

    private fun wrapController(
        controller: Controller,
        onStart: () -> Unit,
        onEnd: () -> Unit,
    ): Controller {
        return object : Controller by controller {
            override fun createTransitionController(): TransitionAnimator.Controller {
                val delegate = controller.createTransitionController()
                return object : TransitionAnimator.Controller by delegate {
                    override fun onTransitionAnimationStart(isExpandingFullyAbove: Boolean) {
                        delegate.onTransitionAnimationStart(isExpandingFullyAbove)
                        onStart()
                    }

                    override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
                        delegate.onTransitionAnimationEnd(isExpandingFullyAbove)
                        onEnd()
                    }
                }
            }
        }
    }

    /**
     * Synchronize the next draw of the [viewToMove] and [animationRoot] view roots so that they are
     * performed at the same time, in the same transaction. This is necessary to make sure that the
     * [viewToMove] is drawn in the overlay at the same time as it is removed from its original
     * position (or inversely, removed from the overlay when the elements is moved back to its
     * original position).
     */
    private fun synchronizeNextDraw(viewToMove: View?, animationRoot: View, then: () -> Unit) {
        if (viewToMove == null) {
            then()
            return
        }

        ViewRootSync.synchronizeNextDraw(viewToMove, animationRoot, then)
        viewToMove.invalidate()
        animationRoot.invalidate()
    }

    /**
     * Runs the actual animation.
     *
     * @param syncOnEnd Whether to synchronize drawing of the frames across the target element
     *   window and the transition root window. Must be true when these two are not the same window,
     *   to avoid flicker due to the repositioning of the target element.
     */
    private fun startAnimation(
        originController: Controller,
        targetController: Controller,
        transitionRoot: ViewGroup,
        syncOnEnd: Boolean = false,
    ) {
        val startController =
            originController.createTransitionController().apply {
                transitionContainer = transitionRoot
            }
        val endController =
            targetController.createTransitionController().apply {
                transitionContainer = transitionRoot
            }

        val controller =
            object : TransitionAnimator.Controller {
                override var transitionContainer: ViewGroup
                    get() = startController.transitionContainer
                    set(value) {
                        startController.transitionContainer = value
                        endController.transitionContainer = value
                    }

                override val isLaunching: Boolean = true

                override fun createAnimatorState(): TransitionAnimator.State {
                    return startController.createAnimatorState()
                }

                override fun onTransitionAnimationStart(isExpandingFullyAbove: Boolean) {
                    startController.onTransitionAnimationStart(isExpandingFullyAbove)
                    endController.onTransitionAnimationStart(isExpandingFullyAbove)
                }

                override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
                    val onEnd = {
                        originController.stopDrawingInOverlay()
                        targetController.stopDrawingInOverlay()
                        startController.onTransitionAnimationEnd(isExpandingFullyAbove)
                        endController.onTransitionAnimationEnd(isExpandingFullyAbove)

                        if (syncOnEnd) {
                            // Synchronization is only necessary if the target container needs to be
                            // moved to the origin's window in order to avoid flickers of the target
                            // element, which is the only one visible at this time.
                            synchronizeNextDraw(
                                targetController.transitionContainer.viewRootImpl?.view,
                                transitionRoot,
                                then = {},
                            )
                        }
                    }

                    if (Flags.sceneContainer()) {
                        onEnd()
                    } else {
                        transitionRoot.context.mainExecutor.execute { onEnd() }
                    }
                }

                override fun onTransitionAnimationProgress(
                    state: TransitionAnimator.State,
                    progress: Float,
                    linearProgress: Float,
                ) {
                    startController.onTransitionAnimationProgress(state, progress, linearProgress)
                    // The end element is visible iff the starting element is not visible.
                    state.visible = !state.visible
                    endController.onTransitionAnimationProgress(state, progress, linearProgress)
                }
            }

        transitionAnimator.startAnimation(
            controller,
            calculateEndState = { endController.createAnimatorState() },
            windowBackgroundColor = targetController.backgroundColor,
            startVelocity = PointF(0f, 0f),
            springParams = SPRING_PARAMS,
            useDynamicPivot = true,
            useWobblyLanding = TransitionAnimator.wobblyLandingEnabled(),
        )
    }
}
