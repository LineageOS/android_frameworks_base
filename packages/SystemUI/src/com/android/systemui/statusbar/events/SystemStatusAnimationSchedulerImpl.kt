/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.events

import android.os.Process
import android.provider.DeviceConfig
import android.view.Display
import androidx.core.animation.Animator
import androidx.core.animation.AnimatorListenerAdapter
import androidx.core.animation.AnimatorSet
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import com.android.systemui.dump.DumpManager
import com.android.systemui.privacy.PrivacyConfig
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.AnimatingIn
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.AnimatingOut
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.AnimationQueued
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.Idle
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.RunningChipAnim
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState.ShowingPersistentDot
import com.android.systemui.statusbar.window.StatusBarWindowControllerStore
import com.android.systemui.util.Assert
import com.android.systemui.util.time.SystemClock
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

/**
 * Scheduler for system status events. Obeys the following principles:
 * ```
 *      - Waits 100 ms to schedule any event for debouncing/prioritization
 *      - Simple prioritization: Privacy > Battery > Connectivity (encoded in [StatusEvent])
 *      - Only schedules a single event, and throws away lowest priority events
 * ```
 *
 * There are 4 basic stages of animation at play here:
 * ```
 *      1. System chrome animation OUT
 *      2. Chip animation IN
 *      3. Chip animation OUT; potentially into a dot
 *      4. System chrome animation IN
 * ```
 *
 * Thus we can keep all animations synchronized with two separate ValueAnimators, one for system
 * chrome and the other for the chip. These can animate from 0,1 and listeners can parameterize
 * their respective views based on the progress of the animator.
 */
@OptIn(FlowPreview::class)
@PerDisplaySingleton
open class SystemStatusAnimationSchedulerImpl
@Inject
constructor(
    @DisplayAware private val coordinator: SystemEventCoordinator,
    @DisplayAware private val chipAnimationController: SystemEventChipAnimationController,
    @DisplayAware private val displayId: Int,
    private val statusBarWindowControllerStore: StatusBarWindowControllerStore,
    private val dumpManager: DumpManager,
    private val systemClock: SystemClock,
    @DisplayAware private val coroutineScope: CoroutineScope,
    private val logger: SystemStatusAnimationSchedulerLogger?,
    @Main private val mainCoroutineContext: CoroutineContext,
    @Main private val mainExecutor: Executor,
    private val privacyConfig: PrivacyConfig,
) : SystemStatusAnimationScheduler {

    companion object {
        private const val PROPERTY_ENABLE_IMMERSIVE_INDICATOR = "enable_immersive_indicator"
    }

    /** Contains the StatusEvent that is going to be displayed next. */
    private var scheduledEvent = MutableStateFlow<StatusEvent?>(null)

    /**
     * The currently displayed status event. (This is null in all states except ANIMATING_IN and
     * CHIP_ANIMATION_RUNNING)
     */
    private var currentlyDisplayedEvent: StatusEvent? = null

    private val _animationState = MutableStateFlow(Idle)
    override val animationState = _animationState.asStateFlow()

    /** True if the persistent privacy dot should be active */
    var hasPersistentDot = false
        protected set

    /** Set of currently registered listeners */
    protected val listeners = mutableSetOf<SystemStatusAnimationCallback>()

    /** The job that is controlling the animators of the currently displayed status event. */
    private var currentlyRunningAnimationJob: Job? = null

    /** The job that is controlling the animators when an event is cancelled. */
    private var eventCancellationJob: Job? = null

    private val dumpableName: String

    init {
        coordinator.attachScheduler(this)
        val dumpableTagSuffix =
            if (displayId == Display.DEFAULT_DISPLAY) {
                ""
            } else {
                displayId.toString()
            }
        dumpableName = "$TAG$dumpableTagSuffix"
        dumpManager.registerCriticalDumpable(dumpableName, this)

        coroutineScope.launch(context = mainCoroutineContext) {
            // Wait for animationState to become ANIMATION_QUEUED and scheduledEvent to be non null.
            // Once this combination is stable for at least DEBOUNCE_DELAY, then start a chip enter
            // animation
            _animationState
                .combine(scheduledEvent) { animationState, scheduledEvent ->
                    Pair(animationState, scheduledEvent)
                }
                .debounce(DEBOUNCE_DELAY)
                .collect { (animationState, event) ->
                    if (animationState == AnimationQueued && event != null) {
                        startAnimationLifecycle(event)
                        scheduledEvent.value = null
                    }
                }
        }

        coroutineScope.launch(context = mainCoroutineContext) {
            _animationState.collect { logger?.logAnimationStateUpdate(it) }
        }
    }

    override fun stop() {
        dumpManager.unregisterDumpable(dumpableName)
        mainExecutor.execute {
            coordinator.stopObserving()
            listeners.clear()
            chipAnimationController.stop()
        }
    }

    override fun onStatusEvent(event: StatusEvent) {
        Assert.isMainThread()

        val priorityCondition =
            (event.priority >= (scheduledEvent.value?.priority ?: -1)) &&
                (event.priority >= (currentlyDisplayedEvent?.priority ?: -1))

        // Ignore any updates until the system is up and running. However, for important events that
        // request to be force visible (like privacy), ignore whether it's too early.
        if ((isTooEarly() && !event.forceVisible) || !isImmersiveIndicatorEnabled()) {
            return
        }

        if (
            privacyConfig.locationAvailable &&
                event is PrivacyEvent &&
                event.privacyItems.isNotEmpty() &&
                hasPersistentDot
        ) {
            // Privacy events have different dot colors depending on the type of privacy event.
            // If we are already showing a persistent dot, we need to notify the listener to update
            // the UI if another privacy event comes in.
            // This happens for example when quickly switching between an app that requests only
            // location, and one that requests any other privacy item(s).
            logger?.logNotifyEvent(event)
            notifyTransitionToPersistentDot(event)
        } else if (priorityCondition && !hasPersistentDot) {
            // An event can only be scheduled if no other event is in progress or it has equal or
            // higher priority. If a persistent dot is currently displayed, don't schedule the
            // event.
            logger?.logScheduleEvent(event)
            scheduleEvent(event)
        } else if (currentlyDisplayedEvent?.shouldUpdateFromEvent(event) == true) {
            logger?.logUpdateEvent(event, _animationState.value)
            currentlyDisplayedEvent?.updateFromEvent(event)
            if (event.forceVisible) hasPersistentDot = true
        } else if (scheduledEvent.value?.shouldUpdateFromEvent(event) == true) {
            logger?.logUpdateEvent(event, _animationState.value)
            scheduledEvent.value?.updateFromEvent(event)
        } else {
            logger?.logIgnoreEvent(event)
        }
    }

    override fun removePersistentDot() {
        Assert.isMainThread()

        if (_animationState.value == AnimationQueued) {
            // If we're in the queued state, it means an event has been scheduled but the
            // debounce period hasn't passed yet. If we're removing the dot, it's because the
            // event that triggered the animation is no longer active, so we should just cancel
            // the animation
            scheduledEvent.value = null
            _animationState.value = Idle
            return
        }

        // If there is an event scheduled currently, set its forceVisible flag to false, such that
        // it will never transform into a persistent dot
        scheduledEvent.value?.forceVisible = false

        // Nothing else to do if hasPersistentDot is already false
        if (!hasPersistentDot) return
        // Set hasPersistentDot to false. If the animationState is anything before ANIMATING_OUT,
        // the disappear animation will not animate into a dot but remove the chip entirely
        hasPersistentDot = false

        if (_animationState.value == ShowingPersistentDot) {
            // if we are currently showing a persistent dot, hide it and update the animationState
            notifyHidePersistentDot()
            if (scheduledEvent.value != null) {
                _animationState.value = AnimationQueued
            } else {
                _animationState.value = Idle
            }
        } else if (_animationState.value == AnimatingOut) {
            // if we are currently animating out, hide the dot. The animationState will be updated
            // once the animation has ended in the onAnimationEnd callback
            notifyHidePersistentDot()
        }
    }

    protected fun isTooEarly(): Boolean {
        return systemClock.uptimeMillis() - Process.getStartUptimeMillis() < MIN_UPTIME
    }

    protected fun isImmersiveIndicatorEnabled(): Boolean {
        return DeviceConfig.getBoolean(
            DeviceConfig.NAMESPACE_PRIVACY,
            PROPERTY_ENABLE_IMMERSIVE_INDICATOR,
            true,
        )
    }

    /** Clear the scheduled event (if any) and schedule a new one */
    private fun scheduleEvent(event: StatusEvent) {
        scheduledEvent.value = event
        if (currentlyDisplayedEvent != null && eventCancellationJob?.isActive != true) {
            // cancel the currently displayed event. As soon as the event is animated out, the
            // scheduled event will be displayed.
            cancelCurrentlyDisplayedEvent()
            return
        }
        if (_animationState.value == Idle) {
            // If we are in IDLE state, set it to ANIMATION_QUEUED now
            _animationState.value = AnimationQueued
        }
    }

    /**
     * Cancels the currently displayed event by animating it out. This function should only be
     * called if the animationState is ANIMATING_IN or RUNNING_CHIP_ANIM, or in other words whenever
     * currentlyRunningEvent is not null
     */
    private fun cancelCurrentlyDisplayedEvent() {
        eventCancellationJob =
            coroutineScope.launch(context = mainCoroutineContext) {
                withTimeout(APPEAR_ANIMATION_DURATION) {
                    // wait for animationState to become RUNNING_CHIP_ANIM, then cancel the running
                    // animation job and run the disappear animation immediately
                    _animationState.first { it == RunningChipAnim }
                    currentlyRunningAnimationJob?.cancel()
                    runChipDisappearAnimation()
                }
            }
    }

    /**
     * Takes the currently scheduled Event and (using the coroutineScope) animates it in and out
     * again after displaying it for DISPLAY_LENGTH ms. This function should only be called if there
     * is an event scheduled (and currentlyDisplayedEvent is null)
     */
    private fun startAnimationLifecycle(event: StatusEvent) {
        Assert.isMainThread()
        hasPersistentDot = event.forceVisible

        if (!event.showAnimation && event.forceVisible) {
            // If animations are turned off, we'll transition directly to the dot
            _animationState.value = ShowingPersistentDot
            notifyTransitionToPersistentDot(event)
            return
        }

        currentlyDisplayedEvent = event

        chipAnimationController.prepareChipAnimation(event.viewCreator)
        currentlyRunningAnimationJob =
            coroutineScope.launch(context = mainCoroutineContext) {
                runChipAppearAnimation()
                announceForAccessibilityIfNeeded(event)
                delay(APPEAR_ANIMATION_DURATION + DISPLAY_LENGTH)
                runChipDisappearAnimation()
            }
    }

    private fun announceForAccessibilityIfNeeded(event: StatusEvent) {
        val description = event.contentDescription ?: return
        if (!event.shouldAnnounceAccessibilityEvent) return
        chipAnimationController.announceForAccessibility(description)
    }

    /**
     * 1. Define a total budget for the chip animation (1500ms)
     * 2. Send out callbacks to listeners so that they can generate animations locally
     * 3. Update the scheduler state so that clients know where we are
     * 4. Maybe: provide scaffolding such as: dot location, margins, etc
     * 5. Maybe: define a maximum animation length and enforce it. Probably only doable if we
     *    collect all of the animators and run them together.
     */
    private fun runChipAppearAnimation() {
        Assert.isMainThread()
        if (hasPersistentDot) {
            statusBarWindowControllerStore
                .forDisplay(displayId)
                ?.setForceStatusBarVisible(
                    true,
                    source = "SystemStatusAnimSchedule#runChipAppearAnimation",
                )
        }
        _animationState.value = AnimatingIn

        val animSet = collectStartAnimations()
        if (animSet.totalDuration > 500) {
            throw IllegalStateException(
                "System animation total length exceeds budget. " +
                    "Expected: 500, actual: ${animSet.totalDuration}"
            )
        }
        animSet.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    _animationState.value = RunningChipAnim
                }
            }
        )
        animSet.start()
    }

    private fun runChipDisappearAnimation() {
        Assert.isMainThread()
        val animSet2 = collectFinishAnimations()
        _animationState.value = AnimatingOut
        animSet2.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    _animationState.value =
                        when {
                            hasPersistentDot -> ShowingPersistentDot
                            scheduledEvent.value != null -> AnimationQueued
                            else -> Idle
                        }
                    statusBarWindowControllerStore
                        .forDisplay(displayId)
                        ?.setForceStatusBarVisible(
                            false,
                            source = "SystemStatusAnimSchedule#runChipDisappearAnimation",
                        )
                }
            }
        )
        animSet2.start()

        // currentlyDisplayedEvent is set to null before the animation has ended such that new
        // events can be scheduled during the disappear animation. We don't want to miss e.g. a new
        // privacy event being scheduled during the disappear animation, otherwise we could end up
        // with e.g. an active microphone but no privacy dot being displayed.
        currentlyDisplayedEvent = null
    }

    private fun collectStartAnimations(): AnimatorSet {
        val animators = mutableListOf<Animator>()
        listeners.forEach { listener ->
            listener.onSystemEventAnimationBegin()?.let { anim -> animators.add(anim) }
        }
        animators.add(chipAnimationController.onSystemEventAnimationBegin())

        return AnimatorSet().also { it.playTogether(animators) }
    }

    private fun collectFinishAnimations(): AnimatorSet {
        val animators = mutableListOf<Animator>()
        listeners.forEach { listener ->
            listener.onSystemEventAnimationFinish(hasPersistentDot)?.let { anim ->
                animators.add(anim)
            }
        }
        animators.add(chipAnimationController.onSystemEventAnimationFinish(hasPersistentDot))
        if (hasPersistentDot) {
            val dotAnim = notifyTransitionToPersistentDot(currentlyDisplayedEvent)
            if (dotAnim != null) {
                animators.add(dotAnim)
            }
        }

        return AnimatorSet().also { it.playTogether(animators) }
    }

    private fun notifyTransitionToPersistentDot(event: StatusEvent?): Animator? {
        logger?.logTransitionToPersistentDotCallbackInvoked()
        val anims: List<Animator> =
            listeners.mapNotNull {
                var privacyItems: List<PrivacyItem>? = null
                if (privacyConfig.locationAvailable && event is PrivacyEvent) {
                    privacyItems = event.privacyItems
                }
                it.onSystemStatusAnimationTransitionToPersistentDot(
                    event?.contentDescription,
                    privacyItems,
                )
            }
        if (anims.isNotEmpty()) {
            val aSet = AnimatorSet()
            aSet.playTogether(anims)
            return aSet
        }

        return null
    }

    private fun notifyHidePersistentDot(): Animator? {
        Assert.isMainThread()
        logger?.logHidePersistentDotCallbackInvoked()
        val anims: List<Animator> = listeners.mapNotNull { it.onHidePersistentDot() }

        if (anims.isNotEmpty()) {
            val aSet = AnimatorSet()
            aSet.playTogether(anims)
            return aSet
        }

        return null
    }

    override fun addCallback(listener: SystemStatusAnimationCallback) {
        Assert.isMainThread()

        if (listeners.isEmpty()) {
            coordinator.startObserving()
        }
        listeners.add(listener)
    }

    override fun removeCallback(listener: SystemStatusAnimationCallback) {
        Assert.isMainThread()

        listeners.remove(listener)
        if (listeners.isEmpty()) {
            coordinator.stopObserving()
        }
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("Scheduled event: ${scheduledEvent.value}")
        pw.println("Currently displayed event: $currentlyDisplayedEvent")
        pw.println("Has persistent privacy dot: $hasPersistentDot")
        pw.println("Animation state: ${_animationState.value}")
        pw.println("Listeners:")
        if (listeners.isEmpty()) {
            pw.println("(none)")
        } else {
            listeners.forEach { pw.println("  $it") }
        }
    }
}

private const val TAG = "SystemStatusAnimationSchedulerImpl"
