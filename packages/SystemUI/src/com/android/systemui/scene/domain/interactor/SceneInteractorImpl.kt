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

package com.android.systemui.scene.domain.interactor

import android.content.ComponentCallbacks2
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.android.app.tracing.TraceStateLogger
import com.android.app.tracing.TrackGroupUtils
import com.android.app.tracing.coroutines.TrackTracer
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.Flags.blackScreenOnSceneContainerStartFix
import com.android.systemui.Flags.supervisionLockscreenScene
import com.android.systemui.authentication.domain.interactor.AuthenticationInteractor
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.deviceentry.domain.interactor.DeviceUnlockedInteractor
import com.android.systemui.deviceentry.domain.interactor.RestrictedModeInteractor
import com.android.systemui.deviceentry.domain.interactor.SupervisionRestrictedModeInteractor
import com.android.systemui.dump.util.asIndenting
import com.android.systemui.dump.util.println
import com.android.systemui.keyguard.domain.interactor.KeyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.scenetransition.LockscreenSceneTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.scene.data.repository.SceneContainerRepository
import com.android.systemui.scene.domain.interactor.SceneInteractor.Event
import com.android.systemui.scene.domain.interactor.SceneInteractor.HideOverlayCommand
import com.android.systemui.scene.domain.resolver.SceneResolver
import com.android.systemui.scene.shared.logger.SceneLogger
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.SceneTracing
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.utils.GlobalWindowManager
import dagger.Lazy
import java.io.PrintWriter
import kotlinx.coroutines.CoroutineScope

/**
 * Generic business logic and app state accessors for the scene framework.
 *
 * Note that this class should not depend on state or logic of other modules or features. Instead,
 * other feature modules should depend on and call into this class when their parts of the
 * application state change.
 */
open class SceneInteractorImpl(
    @param:Application protected val applicationScope: CoroutineScope,
    protected val repository: SceneContainerRepository,
    protected val logger: SceneLogger,
    protected val sceneFamilyResolvers: Lazy<Map<SceneKey, @JvmSuppressWildcards SceneResolver>>,
    protected val deviceUnlockedInteractor: Lazy<DeviceUnlockedInteractor>,
    protected val keyguardEnabledInteractor: Lazy<KeyguardEnabledInteractor>,
    protected val restrictedModeInteractor: Lazy<RestrictedModeInteractor>,
    protected val supervisionRestrictedModeInteractor: Lazy<SupervisionRestrictedModeInteractor>,
    protected val disabledContentInteractor: DisabledContentInteractor,
    protected val shadeModeInteractor: ShadeModeInteractor,
    protected val authenticationInteractor: Lazy<AuthenticationInteractor>,
    protected val lockscreenSceneTransitionInteractor: Lazy<LockscreenSceneTransitionInteractor>,
    protected val globalWindowManager: GlobalWindowManager,
) : SceneInteractor {

    override val allContentKeys: List<ContentKey> = repository.allContentKeys

    override val transitionState: TransitionState
        get() = repository.transitionState

    private val visibilityTraceLogger =
        TraceStateLogger(
            TrackGroupUtils.trackGroup(
                groupName = SceneTracing.GROUP_NAME,
                trackName = SceneTracing.Tracks.VISIBILITY,
            ),
            instantEvent = false,
        )

    private var previouslyLoggedIsVisible: IsVisibleWithLoggingReason? = null

    override val isVisible: Boolean by derivedStateOf {
        val calculated = isVisibleWithLoggingReason()
        if (calculated != previouslyLoggedIsVisible) {
            if (calculated.value != previouslyLoggedIsVisible?.value) {
                visibilityTraceLogger.log(if (calculated.value) "visible" else "invisible")
                if (previouslyLoggedIsVisible?.value == true && !calculated.value) {
                    // Became invisible.
                    TrackTracer.instantForGroup(
                        groupName = SceneTracing.GROUP_NAME,
                        trackName = SceneTracing.Tracks.MEMORY,
                        event = { SceneTracing.Events.TRIM_MEMORY },
                    )
                    globalWindowManager.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
                }

                logger.logVisibilityChange(
                    from = previouslyLoggedIsVisible?.value ?: true,
                    to = calculated.value,
                    reason = calculated.loggingReason,
                )
            } else {
                logger.logVisibilityRejection(
                    to = calculated.value,
                    reason = calculated.loggingReason,
                )
            }

            previouslyLoggedIsVisible = calculated
        }

        calculated.value
    }

    override fun changeScene(
        toScene: SceneKey,
        loggingReason: String,
        transitionKey: TransitionKey?,
        keyguardState: KeyguardState?,
        forceSettleToTargetScene: Boolean,
        hideOverlays: HideOverlayCommand,
    ) {
        if (keyguardState != null) {
            lockscreenSceneTransitionInteractor.get().setNextLockscreenTargetState(keyguardState)
        }

        val currentSceneKey = currentSceneAsState
        var resolvedScene = sceneFamilyResolvers.get()[toScene]?.resolvedScene?.value ?: toScene

        if (resolvedScene == currentSceneKey && forceSettleToTargetScene) {
            logger.logSceneChangeCancellation(scene = resolvedScene, keyguardState = keyguardState)
            repository.freezeAndAnimateToCurrentState()
        }

        when (hideOverlays) {
            HideOverlayCommand.HideAll -> {
                transitionState.currentOverlays.forEach {
                    hideOverlay(it, "Hiding overlay ${it.debugName} due to scene change request")
                }
            }
            is HideOverlayCommand.HideSome -> {
                hideOverlays.overlays.forEach {
                    hideOverlay(it, "Hiding overlay ${it.debugName} due to scene change request")
                }
            }
            HideOverlayCommand.HideNone -> {}
        }
        restrictedModeInteractor.get().modifyOverlaysOnSceneChange(toScene)
        if (supervisionLockscreenScene()) {
            resolvedScene = supervisionRestrictedModeInteractor.get().redirectScene(resolvedScene)
        }

        if (
            !validateSceneChange(
                from = currentSceneKey,
                to = resolvedScene,
                loggingReason = loggingReason,
            )
        ) {
            return
        }

        logger.logSceneChanged(
            from = currentSceneKey,
            to = resolvedScene,
            keyguardState = keyguardState,
            reason = loggingReason,
            isInstant = false,
        )

        repository.changeScene(resolvedScene, transitionKey)
    }

    override fun snapToGoneForUnlockedPowerLaunchGesture(
        loggingReason: String,
        hideOverlays: HideOverlayCommand,
        keyguardState: KeyguardState?,
    ) {
        snapToScene(
            Scenes.Gone,
            loggingReason,
            hideOverlays,
            keyguardState,
            // Only allowed for unlocked power gesture! Do not emulate this!
            skipValidateSceneChange = true,
        )
    }

    override fun snapToScene(
        toScene: SceneKey,
        loggingReason: String,
        hideOverlays: HideOverlayCommand,
        keyguardState: KeyguardState?,
    ) {
        snapToScene(
            toScene,
            loggingReason,
            hideOverlays,
            keyguardState,
            skipValidateSceneChange = false,
        )
    }

    private fun snapToScene(
        toScene: SceneKey,
        loggingReason: String,
        hideOverlays: HideOverlayCommand,
        keyguardState: KeyguardState?,
        // Whether to skip validating the scene change. This should *always* be false unless we're
        // doing the unlocked power launch gesture, which is the only case where System UI can
        // unilaterally unlock the device and return to Gone despite the device being locked.
        skipValidateSceneChange: Boolean = false,
    ) {
        if (keyguardState != null) {
            lockscreenSceneTransitionInteractor.get().setNextLockscreenTargetState(keyguardState)
        }

        val currentSceneKey = currentSceneAsState
        var resolvedScene = sceneFamilyResolvers.get()[toScene]?.resolvedScene?.value ?: toScene
        if (supervisionLockscreenScene()) {
            resolvedScene = supervisionRestrictedModeInteractor.get().redirectScene(resolvedScene)
        }
        if (
            !skipValidateSceneChange &&
                !validateSceneChange(
                    from = currentSceneKey,
                    to = resolvedScene,
                    loggingReason = loggingReason,
                )
        ) {
            when (hideOverlays) {
                HideOverlayCommand.HideAll ->
                    repository.instantlyTransitionTo(overlays = emptySet())
                HideOverlayCommand.HideNone -> Unit
                is HideOverlayCommand.HideSome -> {
                    repository.instantlyTransitionTo(
                        overlays = transitionState.currentOverlays - hideOverlays.overlays.toSet()
                    )
                }
            }
            return
        }

        logger.logSceneChanged(
            from = currentSceneKey,
            to = resolvedScene,
            keyguardState = keyguardState,
            reason =
                loggingReason +
                    if (skipValidateSceneChange) {
                        " - skipped validation"
                    } else {
                        ""
                    },
            isInstant = true,
        )

        val overlaysToSet =
            when (hideOverlays) {
                HideOverlayCommand.HideAll -> emptySet()
                HideOverlayCommand.HideNone -> null
                is HideOverlayCommand.HideSome ->
                    transitionState.currentOverlays - hideOverlays.overlays.toSet()
            }
        repository.instantlyTransitionTo(scene = resolvedScene, overlays = overlaysToSet)
    }

    override fun showOverlay(
        overlay: OverlayKey,
        loggingReason: String,
        transitionKey: TransitionKey?,
    ) {
        if (!validateOverlayChange(to = overlay, loggingReason = loggingReason)) {
            return
        }

        logger.logOverlayChangeRequested(to = overlay, reason = loggingReason)

        repository.showOverlay(overlay = overlay, transitionKey = transitionKey)
    }

    override fun hideOverlay(
        overlay: OverlayKey,
        loggingReason: String,
        transitionKey: TransitionKey?,
    ) {
        if (!validateOverlayChange(from = overlay, loggingReason = loggingReason)) {
            return
        }

        logger.logOverlayChangeRequested(from = overlay, reason = loggingReason)

        repository.hideOverlay(overlay = overlay, transitionKey = transitionKey)
    }

    override fun instantlyShowOverlay(overlay: OverlayKey, loggingReason: String) {
        if (!validateOverlayChange(to = overlay, loggingReason = loggingReason)) {
            return
        }

        logger.logOverlayChangeRequested(to = overlay, reason = loggingReason)

        repository.instantlyTransitionTo(overlays = transitionState.currentOverlays + overlay)
    }

    override fun instantlyHideOverlay(overlay: OverlayKey, loggingReason: String) {
        if (!validateOverlayChange(from = overlay, loggingReason = loggingReason)) {
            return
        }

        logger.logOverlayChangeRequested(from = overlay, reason = loggingReason)

        repository.instantlyTransitionTo(overlays = transitionState.currentOverlays - overlay)
    }

    override fun replaceOverlay(
        from: OverlayKey,
        to: OverlayKey,
        loggingReason: String,
        transitionKey: TransitionKey?,
    ) {
        if (!validateOverlayChange(from = from, to = to, loggingReason = loggingReason)) {
            return
        }

        logger.logOverlayChangeRequested(from = from, to = to, reason = loggingReason)

        repository.replaceOverlay(from = from, to = to, transitionKey = transitionKey)
    }

    override fun handleEvent(event: Event) {
        logger.logEvent(event)

        // Apply the event to modify all the necessary states so the next read from isVisible
        // reflects the right value.
        updateStates(event)
    }

    override fun dump(printWriter: PrintWriter) {
        with(printWriter.asIndenting()) {
            with(isVisibleWithLoggingReason()) {
                println("isVisible", "$value (reason=\"$loggingReason\")")
            }
            println("currentScene", transitionState.currentScene.debugName)
            println(
                "currentOverlays",
                transitionState.currentOverlays.joinToString { it.debugName },
            )
        }
    }

    /**
     * Takes the given [event] and updates the [repository][SceneContainerRepository] with the
     * necessary states that will be needed to calculate the visibility state later.
     */
    private fun updateStates(event: Event) {
        when (event) {
            is Event.RemoteUserInputStart -> {
                logger.logRemoteUserInputStarted(event.loggingReason)
                repository.isRemoteUserInputOngoing = true
            }

            Event.SceneContainerUserInputStart -> {
                logger.logUserInputFinished(transitionState)
                repository.isSceneContainerUserInputOngoing = true
            }

            Event.UserInputEnd -> {
                repository.isRemoteUserInputOngoing = false
                repository.isSceneContainerUserInputOngoing = false
            }

            Event.TransitionAnimationStart -> {
                (repository.activeTransitionAnimationCount++).also {
                    check(it < 10) {
                        "Number of active transition animations is too high. Something must be" +
                            " calling onTransitionAnimationStart too many times!"
                    }
                }
            }

            Event.TransitionAnimationEnd,
            Event.TransitionAnimationCancel -> {
                (repository.activeTransitionAnimationCount--).also {
                    check(it >= 0) {
                        "Number of active transition animations is negative. Something must be" +
                            " calling onTransitionAnimationEnd or onTransitionAnimationCancelled too" +
                            " many times!"
                    }
                }
            }

            is Event.DeviceProvisioningChange -> {
                repository.isDeviceProvisioned = event.isDeviceProvisioned
            }

            is Event.DeviceUnlockChange -> {
                repository.isDeviceUnlocked = event.isDeviceUnlocked
            }

            is Event.AlternateBouncerVisibilityChange -> {
                repository.isAlternateBouncerVisible = event.isVisible
            }

            is Event.HeadsUpNotificationVisibilityChange -> {
                repository.isHeadsUpVisible = event.isVisible
            }

            is Event.SurfaceBehindAnimationChange -> {
                repository.isSurfaceBehindAnimating = event.isAnimating
            }

            is Event.IdleSceneEnteredComposition -> {
                repository.composedIdleScene = event.scene
            }

            is Event.IdleSceneExitedComposition -> {
                if (repository.composedIdleScene == event.scene) {
                    repository.composedIdleScene = null
                }
            }
        }
    }

    private fun isVisibleWithLoggingReason(): IsVisibleWithLoggingReason {
        return when {
            !repository.isDeviceProvisioned && repository.isDeviceUnlocked ->
                IsVisibleWithLoggingReason(false, "device unlocked and not provisioned")

            transitionState.isTransitioningFromOrTo(Scenes.Communal) ||
                transitionState.isIdle(Scenes.Communal) ->
                IsVisibleWithLoggingReason(true, "on or transitioning to/from communal")

            repository.isSurfaceBehindAnimating ->
                IsVisibleWithLoggingReason(true, "animating surface behind")

            repository.isHeadsUpVisible -> IsVisibleWithLoggingReason(true, "showing a HUN")

            repository.isAlternateBouncerVisible ->
                IsVisibleWithLoggingReason(true, "showing alternate bouncer")

            repository.isRemoteUserInputOngoing ->
                IsVisibleWithLoggingReason(true, "remote user input ongoing")

            repository.activeTransitionAnimationCount > 0 ->
                IsVisibleWithLoggingReason(true, "active transition animation")

            else ->
                when (transitionState) {
                    is TransitionState.Idle ->
                        when {
                            hasNonTransparentContent(transitionState.currentScene) ->
                                IsVisibleWithLoggingReason(
                                    true,
                                    "scene has non-transparent content",
                                )

                            transitionState.currentOverlays.isNotEmpty() ->
                                IsVisibleWithLoggingReason(true, "overlay is shown")

                            // If the current scene is idle and transparent, the SceneWindowRootView
                            // should be made INVISIBLE. When SceneWindowRootView is INVISIBLE,
                            // composition of its contents will be paused (see ViewLifecycleOwner in
                            // RepeatWhenAttached - it will toggle to lifecycle state CREATED). If
                            // we made the SceneWindowRootView invisible immediately here, this
                            // could happen before the transparent scene has composed.
                            //
                            // However, the handling of swipe gestures on scenes currently relies on
                            // SceneContainer composing before it can react on the configured
                            // UserActions of the scene's UserActionsViewModel. This applies to
                            // transparent scenes too.
                            //
                            // Thus, we delay toggling the View to INVISIBLE until the transparent
                            // scene has composed (and is ready to handle input events).
                            blackScreenOnSceneContainerStartFix() &&
                                repository.composedIdleScene != transitionState.currentScene ->
                                IsVisibleWithLoggingReason(
                                    true,
                                    "waiting for ${transitionState.currentScene.debugName} to be composed (currently composed: ${repository.composedIdleScene?.debugName ?: "<none>"})",
                                )

                            transitionState.currentScene == Scenes.Occluded ->
                                IsVisibleWithLoggingReason(false, "occluded")

                            else -> IsVisibleWithLoggingReason(false, "scene is Gone")
                        }

                    is TransitionState.Transition -> {
                        IsVisibleWithLoggingReason(true, "in transition")
                    }
                }
        }
    }

    override fun onSceneContainerUserInputStarted() {
        handleEvent(Event.SceneContainerUserInputStart)
    }

    override fun onRemoteUserInputStarted(loggingReason: String) {
        handleEvent(Event.RemoteUserInputStart(loggingReason))
    }

    override fun onUserInputFinished() {
        handleEvent(Event.UserInputEnd)
    }

    override fun onIdleSceneEnteredComposition(scene: SceneKey) {
        handleEvent(Event.IdleSceneEnteredComposition(scene))
    }

    override fun onIdleSceneExitedComposition(scene: SceneKey) {
        handleEvent(Event.IdleSceneExitedComposition(scene))
    }

    override fun startTransitionImmediately(transition: TransitionState.Transition) {
        repository.startTransitionImmediately(transition)
    }

    /**
     * Validates that the given scene change is allowed.
     *
     * Will throw a runtime exception for illegal states (for example, attempting to change to a
     * scene that's not part of the current scene framework configuration).
     *
     * @param from The current scene being transitioned away from
     * @param to The desired destination scene to transition to
     * @param loggingReason The reason why the transition is requested, for logging purposes
     * @return `true` if the scene change is valid; `false` if it shouldn't happen
     */
    private fun validateSceneChange(from: SceneKey, to: SceneKey, loggingReason: String): Boolean {
        check(
            !shadeModeInteractor.isDualShade || (to != Scenes.Shade && to != Scenes.QuickSettings)
        ) {
            "Can't change scene to ${to.debugName} when dual shade is on!"
        }
        check(!shadeModeInteractor.isSplitShade || (to != Scenes.QuickSettings)) {
            "Can't change scene to ${to.debugName} in split shade mode!"
        }

        if (from == to) {
            logger.logContentChangeRejection(
                from = from,
                to = to,
                originalChangeReason = loggingReason,
                rejectionReason = "${from.debugName} is the same as ${to.debugName}",
            )
            return false
        }

        if (to !in repository.allContentKeys) {
            logger.logContentChangeRejection(
                from = from,
                to = to,
                originalChangeReason = loggingReason,
                rejectionReason = "${to.debugName} isn't present in allContentKeys",
            )
            return false
        }

        if (disabledContentInteractor.isDisabled(to)) {
            logger.logContentChangeRejection(
                from = from,
                to = to,
                originalChangeReason = loggingReason,
                rejectionReason = "${to.debugName} is currently disabled",
            )
            return false
        }

        val inMidTransitionFromGone = transitionState.isTransitioning(from = Scenes.Gone)
        val isChangeAllowed =
            to != Scenes.Gone ||
                inMidTransitionFromGone ||
                deviceUnlockedInteractor.get().deviceUnlockStatus.value.isUnlocked ||
                !authenticationInteractor.get().authenticationMethod.value.isSecure ||
                !keyguardEnabledInteractor.get().isKeyguardEnabled.value

        if (!isChangeAllowed) {
            Log.e(
                TAG,
                "Change to Gone failed validation. Possible race condition between the" +
                    " scene change and unlocking/auth flow propagation. Current transition state" +
                    " is $transitionState. Logging reason for scene change was: $loggingReason",
            )
        }

        return true
    }

    /**
     * Validates that the given overlay change is allowed.
     *
     * Will throw a runtime exception for illegal states.
     *
     * @param from The overlay to be hidden, if any
     * @param to The overlay to be shown, if any
     * @param loggingReason The reason why the transition is requested, for logging purposes
     * @return `true` if the scene change is valid; `false` if it shouldn't happen
     */
    private fun validateOverlayChange(
        from: OverlayKey? = null,
        to: OverlayKey? = null,
        loggingReason: String,
    ): Boolean {
        check(from != null || to != null) {
            "No overlay key provided for requested change." +
                " Current transition state is $transitionState." +
                " Logging reason for overlay change was: $loggingReason"
        }

        check(
            shadeModeInteractor.isDualShade ||
                (to != Overlays.NotificationsShade && to != Overlays.QuickSettingsShade)
        ) {
            "Can't show overlay ${to?.debugName} when dual shade is off!"
        }

        if (to != null && disabledContentInteractor.isDisabled(to)) {
            logger.logContentChangeRejection(
                from = from,
                to = to,
                originalChangeReason = loggingReason,
                rejectionReason = "${to.debugName} is currently disabled",
            )
            return false
        }

        return when {
            to != null && from != null && to == from -> {
                logger.logContentChangeRejection(
                    from = from,
                    to = to,
                    originalChangeReason = loggingReason,
                    rejectionReason = "${from.debugName} is the same as ${to.debugName}",
                )
                false
            }

            to != null && to !in repository.allContentKeys -> {
                logger.logContentChangeRejection(
                    from = from,
                    to = to,
                    originalChangeReason = loggingReason,
                    rejectionReason = "${to.debugName} is not in allContentKeys",
                )
                false
            }

            from != null && from !in transitionState.currentOverlays -> {
                logger.logContentChangeRejection(
                    from = from,
                    to = to,
                    originalChangeReason = loggingReason,
                    rejectionReason = "${from.debugName} is not a current overlay",
                )
                false
            }

            to != null && to in transitionState.currentOverlays -> {
                logger.logContentChangeRejection(
                    from = from,
                    to = to,
                    originalChangeReason = loggingReason,
                    rejectionReason = "${to.debugName} is already a current overlay",
                )
                false
            }

            to == Overlays.Bouncer && deviceUnlockedInteractor.get().isUnlocked -> {
                logger.logContentChangeRejection(
                    from = from,
                    to = to,
                    originalChangeReason = loggingReason,
                    rejectionReason = "Cannot show Bouncer when device already unlocked",
                )
                false
            }

            else -> true
        }
    }

    override fun onTransitionAnimationStart() {
        handleEvent(Event.TransitionAnimationStart)
    }

    override fun onTransitionAnimationEnd() {
        handleEvent(Event.TransitionAnimationEnd)
    }

    override fun onTransitionAnimationCancelled() {
        handleEvent(Event.TransitionAnimationCancel)
    }

    /**
     * Returns `true` if the scene can ever have non-transparent content; `false` otherwise.
     *
     * A scene is not transparent when it contains content that can render, even if only sometimes.
     * A scene does not have non-transparent content when its own layout never shows any UI
     * elements.
     *
     * NOTE: this is not the same as the visibility of the shade window-view as that could become
     * visible when floating elements outside the scene but inside the window-view become visible
     * (examples of such "floating" elements: alternate bouncer, heads-up notifications); these
     * floating elements becoming visible will make the shade window-view visible even if the scene
     * itself never renders anything.
     */
    private fun hasNonTransparentContent(scene: SceneKey): Boolean {
        return when (scene) {
            // THE FOLLOWING SCENES RENDER CONTENT, ALWAYS OR SOMETIMES:
            Scenes.Lockscreen,
            Scenes.QuickSettings,
            Scenes.Shade,
            Scenes.UserSelection,
            Scenes.Supervision,
            Scenes.Communal -> true
            // THE FOLLOWING SCENES NEVER RENDER ANY CONTENT, THEIR LAYOUT IS ALWAYS TRANSPARENT:
            Scenes.Gone,
            Scenes.Occluded,
            Scenes.Dream -> false
            // Note: this is purposely not using the else branch for "all other scenes are false"
            // because we want future devs who add a new SceneKey to have to modify this list and,
            // since SceneKeys are not an enum or a sealed interface/class, there's no other way to
            // enforce that.
            else -> error("Scene ${scene.debugName} needs to be added to a branch above!")
        }
    }

    private data class IsVisibleWithLoggingReason(val value: Boolean, val loggingReason: String)

    companion object {
        private const val TAG = "SceneInteractorImpl"
    }
}
