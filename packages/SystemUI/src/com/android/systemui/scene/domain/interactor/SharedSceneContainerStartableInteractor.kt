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

package com.android.systemui.scene.domain.interactor

import android.util.Log
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.systemui.authentication.domain.interactor.AuthenticationInteractor
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor
import com.android.systemui.bouncer.domain.interactor.SimBouncerInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceUnlockedInteractor
import com.android.systemui.deviceentry.domain.interactor.RestrictedModeInteractor
import com.android.systemui.keyguard.DismissCallbackRegistry
import com.android.systemui.keyguard.WindowManagerLockscreenVisibilityManager
import com.android.systemui.keyguard.data.model.ShowWhenLockedActivityInfoModel
import com.android.systemui.keyguard.domain.interactor.KeyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardOcclusionInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardShowWhileAwakeInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardWakeDirectlyToGoneInteractor
import com.android.systemui.keyguard.domain.interactor.ShowWhileAwakeReason
import com.android.systemui.keyguard.domain.interactor.TrustInteractor
import com.android.systemui.keyguard.domain.model.OcclusionStateModel
import com.android.systemui.keyguard.shared.DriveDreamStateFromOcclusion
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.power.data.model.PowerButtonLaunchEvent
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor.HideOverlayCommand
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.ToAlwaysOnDisplay
import com.android.systemui.util.kotlin.Quad
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.util.kotlin.sample
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Business logic that is shared between different scene container variants (ex. mobile, auto, etc.)
 */
@SysUISingleton
class SharedSceneContainerStartableInteractor
@Inject
constructor(
    private val alternateBouncerInteractor: AlternateBouncerInteractor,
    private val authenticationInteractor: Lazy<AuthenticationInteractor>,
    private val bootInteractor: OnBootTransitionInteractor,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val deviceUnlockedInteractor: DeviceUnlockedInteractor,
    private val dismissCallbackRegistry: DismissCallbackRegistry,
    private val keyguardEnabledInteractor: KeyguardEnabledInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    private val keyguardShowWhileAwakeInteractor: KeyguardShowWhileAwakeInteractor,
    private val occlusionInteractor: KeyguardOcclusionInteractor,
    private val powerInteractor: PowerInteractor,
    private val restrictedModeInteractor: RestrictedModeInteractor,
    private val sceneInteractor: LegacySceneInteractor,
    private val sceneBackInteractor: SceneBackInteractor,
    private val trustInteractor: TrustInteractor,
    private val wakeDirectlyToGoneInteractor: KeyguardWakeDirectlyToGoneInteractor,
    private val windowManagerLockscreenVisibilityManager: WindowManagerLockscreenVisibilityManager,
    private val simBouncerInteractor: SimBouncerInteractor,
) {

    fun maybeShowLockscreenOnStart() {
        // This needs to happen immediately upon start(), we can't wait for onSystemReady,
        // onBootCompleted, or any more reasonable events, since otherwise unlocked app content
        // may be visible during boot. Once those events come through, the
        // WindowManagerLockscreenVisibilityViewModel will take over.
        windowManagerLockscreenVisibilityManager.setLockscreenShowing(
            bootInteractor.showLockscreenOnBoot(),
            "initial lockscreen visibility on start()",
        )
    }

    fun handleBouncerHiding(scope: CoroutineScope) {
        scope.launch {
            repeatWhen(
                condition =
                    authenticationInteractor
                        .get()
                        .authenticationMethod
                        .map { !it.isSecure }
                        .distinctUntilChanged()
            ) {
                sceneInteractor.hideOverlay(
                    overlay = Overlays.Bouncer,
                    loggingReason = "Authentication method changed to a non-secure one.",
                )
            }
        }
    }

    /**
     * Lock the device if the SIM PIN is platform-managed. The SIM will only become unlocked after
     * the device is unlocked.
     */
    fun handlePlatformManagedSimPin(scope: CoroutineScope) {
        scope.launch {
            simBouncerInteractor.isAnySimSecure.collect { isSecure ->
                if (
                    isSecure &&
                        simBouncerInteractor.isSimPinPlatformManaged() &&
                        deviceUnlockedInteractor.deviceUnlockStatus.value.isUnlocked
                ) {
                    deviceEntryInteractor.tryLockNow(
                        debuggingReason = "Platform-managed SIM activated",
                        overrideTrustState = true,
                    )
                }
            }
        }
    }

    /** Restricted mode forces the bouncer overlay to show. One use case is a sim-locked device. */
    fun handleRestrictedMode(scope: CoroutineScope) {
        scope.launch {
            restrictedModeInteractor.isActive.collect { isActive ->
                val unlockStatus = deviceUnlockedInteractor.deviceUnlockStatus.value
                when {
                    isActive -> {
                        switchToScene(
                            targetSceneKey = Scenes.Lockscreen,
                            loggingReason = "SIM unlock required",
                            hideOverlays =
                                HideOverlayCommand.HideSome(
                                    overlays =
                                        listOf(
                                            Overlays.NotificationsShade,
                                            Overlays.QuickSettingsShade,
                                        )
                                ),
                        )
                        sceneInteractor.showOverlay(
                            overlay = Overlays.Bouncer,
                            loggingReason = "Need to authenticate in restricted mode.",
                        )
                    }
                    unlockStatus.isUnlocked &&
                        deviceEntryInteractor.canSwipeToEnter.value == false -> {
                        val loggingReason =
                            "All SIM cards unlocked and device already unlocked and" +
                                " lockscreen doesn't require a swipe to dismiss."
                        switchToScene(targetSceneKey = Scenes.Gone, loggingReason = loggingReason)
                    }
                    else -> {
                        val loggingReason =
                            "All SIM cards unlocked and device still locked" +
                                " or lockscreen still requires a swipe to dismiss."
                        switchToScene(
                            targetSceneKey = Scenes.Lockscreen,
                            loggingReason = loggingReason,
                        )
                    }
                }
            }
        }
    }

    fun handleDeviceEntry() {
        deviceEntryInteractor.handleDeviceUnlockStatusChange()
        deviceEntryInteractor.handleDeviceEntryFromBiometricWhenAlreadyUnlocked()
        deviceEntryInteractor.handleDeviceEntryMetricsLogging()
    }

    fun handlePowerState(scope: CoroutineScope) {
        scope.launch {
            powerInteractor.powerButtonLaunchEvents.collect {
                if (
                    sceneInteractor.transitionState.currentScene == Scenes.Gone ||
                        sceneInteractor.transitionState.isTransitioning(to = Scenes.Gone)
                ) {
                    // Some other flows have already decided to move to Gone, so never go back to
                    // Occluded
                    Log.i(TAG, "Ignoring powerButtonLaunchEvent. Already switching to or in Gone")
                    return@collect
                }

                // If we were entered when the gesture started, we can unlock and return to Gone. We
                // also should do this if we launched while not entered, but can wake directly to
                // Gone (we should never end up Occluded in this case).
                if (
                    it == PowerButtonLaunchEvent.LAUNCH_FROM_ENTERED ||
                        wakeDirectlyToGoneInteractor.canWakeDirectlyToGone.value
                ) {
                    if (
                        deviceUnlockedInteractor.unlockNowForPowerButtonGesture(
                            "double-tap power gesture while asleep/waking from entered"
                        )
                    ) {
                        switchToScene(
                            targetSceneKey = Scenes.Gone,
                            loggingReason = "double-tap power gesture",
                            instantlySnapScenes = true,
                            forDoubleTapPowerGesture = true,
                        )
                    }
                }
            }
        }
        scope.launch {
            powerInteractor.isAsleepEvents.collect { isAsleep ->
                if (isAsleep) {
                    alternateBouncerInteractor.hide()
                    dismissCallbackRegistry.notifyDismissCancelled()
                    val isAodAvailable = keyguardInteractor.isAodAvailable.value

                    switchToScene(
                        targetSceneKey = Scenes.Lockscreen,
                        loggingReason = "device is starting to sleep",
                        transitionKey = ToAlwaysOnDisplay.takeIf { isAodAvailable },
                        keyguardState = getKeyguardStateForWakefulness(isAwake = false),
                        freezeAndAnimateToCurrentState = true,
                    )
                } else {
                    if (wakeDirectlyToGoneInteractor.canWakeDirectlyToGone.value) {
                        switchToScene(
                            targetSceneKey = Scenes.Gone,
                            loggingReason =
                                "device is waking up while we can wake directly to gone",
                            // If we're waking directly to Gone from DOZING (no AOD), there's
                            // nothing visible on screen to animate out, so we should snap.
                            instantlySnapScenes = !keyguardInteractor.isAodAvailable.value,
                        )
                    } else if (restrictedModeInteractor.isActive.value) {
                        sceneInteractor.showOverlay(
                            overlay = Overlays.Bouncer,
                            loggingReason = "device is starting to wake up in restricted mode",
                        )
                    } else if (
                        occlusionInteractor.isKeyguardOccluded.value &&
                            !keyguardInteractor.isDreaming.value
                    ) {
                        switchToScene(
                            targetSceneKey = Scenes.Occluded,
                            loggingReason = "device is waking up while occluded",
                        )
                    }
                }
            }
        }

        scope.launch {
            // Mainly used for tests that are frequently changing keyguard enabled state. There is a
            // race condition on wake up, where checks for keyguard enablement happen on background
            // threads that lead to calls to
            // wakeDirectlyToGoneInteractor.canWakeDirectlyToGone.value retrieving the value too
            // early. See [KeyguardEnabledInteractor#isKeyguardEnabledForUser].
            combine(
                    wakeDirectlyToGoneInteractor.shouldSuppressKeyguard,
                    wakeDirectlyToGoneInteractor.canWakeDirectlyToGone,
                    ::Pair,
                )
                .collect { (shouldSuppressKeyguard, canWakeDirectlyToGone) ->
                    if (shouldSuppressKeyguard && canWakeDirectlyToGone) {
                        switchToScene(
                            targetSceneKey = Scenes.Gone,
                            loggingReason = "keyguard disabled and can wake to gone",
                            instantlySnapScenes = !keyguardInteractor.isAodAvailable.value,
                        )
                    }
                }
        }
    }

    fun handleOcclusionAndDreaming(scope: CoroutineScope) {
        if (DriveDreamStateFromOcclusion.isUnexpectedlyInLegacyMode()) {
            return
        }
        scope.launch {
            combine(
                    occlusionInteractor.showWhenLockedActivityInfo,
                    occlusionInteractor.occlusionState,
                    ::getOcclusionTargetScene,
                )
                .distinctUntilChanged()
                .sample(
                    combine(sceneBackInteractor.backScene, powerInteractor.isAwake, ::Pair),
                    ::Pair,
                )
                .collect { (nextTarget, sampledValues) ->
                    val (backScene, isAwake) = sampledValues

                    when (nextTarget) {
                        Scenes.Dream -> transitionToDream()
                        Scenes.Occluded -> {
                            switchToScene(
                                targetSceneKey = Scenes.Occluded,
                                loggingReason = "occlusionState is APP",
                            )
                        }
                        null -> handleUnocclude(backScene, isAwake)
                    }
                }
        }
    }

    fun handleOcclusion(scope: CoroutineScope) {
        DriveDreamStateFromOcclusion.assertInLegacyMode()
        scope.launch {
            occlusionInteractor.isKeyguardOccluded
                .sample(
                    combine(
                        keyguardInteractor.isDreamingNotDozing,
                        sceneBackInteractor.backScene,
                        powerInteractor.isAwake,
                        ::Triple,
                    )
                ) { occluded, (dreaming, backScene, isAwake) ->
                    Quad(occluded, dreaming, backScene, isAwake)
                }
                .collect { (occluded, dreaming, backScene, isAwake) ->
                    // Dreaming is a special case where the keyguard is occluded, and is handled
                    // separately. See [handleDreamState].
                    if (occluded && !dreaming) {
                        // This does not use the scene family to resolve, as there is a race
                        // condition when they both update state based off of the isKeyguardOccluded
                        // value.
                        switchToScene(Scenes.Occluded, "isKeyguardOccluded == true")
                    } else if (sceneInteractor.currentScene.value == Scenes.Occluded) {
                        if (backScene == Scenes.Communal) {
                            switchToScene(Scenes.Communal, "unoccluded and previously on communal")
                        } else if (deviceEntryInteractor.isDeviceEntered.value) {
                            switchToScene(Scenes.Gone, "unoccluded and device entered")
                        } else if (
                            sceneInteractor.currentOverlays.value.contains(Overlays.Bouncer)
                        ) {
                            // We've unoccluded while the bouncer was showing over an occluding
                            // activity. This can happen if the occluding activity crashed or
                            // finished itself behind the bouncer. It can also happen if a CTS
                            // test/very adversarial user launched a non-SHOW_WHEN_LOCKED activity
                            // with FLAG_DISMISS_KEYGUARD over a SHOW_WHEN_LOCKED activity. In that
                            // case, FLAG_DISMISS_KEYGUARD will cause the bouncer to show, but then
                            // the lack of SHOW_WHEN_LOCKED will cause WM to kill the activity. CTS
                            // tests expect to be able to enter the PIN and unlock the device in
                            // this case, so leave the bouncer visible.
                            switchToScene(
                                Scenes.Lockscreen,
                                "unoccluded and device not entered, " +
                                    "bouncer was showing; leaving it up",
                                hideOverlays = HideOverlayCommand.HideNone,
                                keyguardState = getKeyguardStateForWakefulness(isAwake),
                            )
                        } else {
                            switchToScene(
                                Scenes.Lockscreen,
                                "unoccluded and device not entered",
                                keyguardState = getKeyguardStateForWakefulness(isAwake),
                            )
                        }
                    }
                    if (!occluded) {
                        sceneBackInteractor.removeFromBackStack(
                            "removing occluded from backstack, if present",
                            Scenes.Occluded,
                        )
                    }
                }
        }
    }

    fun handleKeyguardEnabledness(scope: CoroutineScope) {
        // Automatically switches scenes when keyguard is enabled or disabled, as needed.
        scope.launch {
            keyguardEnabledInteractor.isKeyguardEnabled
                .filter { enabled -> !enabled }
                .sample(deviceUnlockedInteractor.isInLockdown)
                .collect { inLockdown ->
                    if (!inLockdown && !deviceEntryInteractor.isDeviceEntered.value) {
                        switchToScene(Scenes.Gone, "Keyguard was disabled")
                    }
                }
        }
    }

    fun notifyKeyguardDismissCancelledCallbacks(scope: CoroutineScope) {
        scope.launch {
            combine(deviceEntryInteractor.isUnlocked, sceneInteractor.currentOverlays.pairwise()) {
                    isUnlocked,
                    overlayChange ->
                    val difference = overlayChange.previousValue - overlayChange.newValue
                    !isUnlocked &&
                        sceneInteractor.currentScene.value != Scenes.Gone &&
                        Overlays.Bouncer in difference
                }
                .collect { notifyKeyguardDismissCancelled ->
                    if (notifyKeyguardDismissCancelled) {
                        dismissCallbackRegistry.notifyDismissCancelled()
                    }
                }
        }
    }

    fun lockWhenDeviceBecomesUntrusted(scope: CoroutineScope) {
        scope.launch {
            trustInteractor.isTrusted.pairwise().collect { (wasTrusted, isTrusted) ->
                if (wasTrusted && !isTrusted && !deviceEntryInteractor.isDeviceEntered.value) {
                    deviceEntryInteractor.tryLockNow(
                        debuggingReason = "Exited trusted environment while device isn't entered",
                        overrideTrustState = true,
                    )
                }
            }
        }
    }

    fun lockWhenKeyguardShowWhenAwake(scope: CoroutineScope) {
        scope.launch {
            keyguardShowWhileAwakeInteractor.showWhileAwakeEvents
                .filter {
                    it == ShowWhileAwakeReason.KEYGUARD_TIMEOUT_WHILE_SCREEN_ON ||
                        it == ShowWhileAwakeReason.KEYGUARD_REENABLED
                }
                .collect { reason ->
                    // If keyguard is enabled, lock and switch to Lockscreen scene if needed.
                    // If it's not enabled, it'll be re-shown when it's enabled again.
                    if (keyguardEnabledInteractor.isKeyguardEnabled.value) {
                        deviceEntryInteractor.tryLockNow(
                            debuggingReason = "Screen timed out or WM#lockNow() called",
                            overrideTrustState = false,
                        )

                        val isOccludedOrDreaming =
                            if (DriveDreamStateFromOcclusion.isEnabled) {
                                getOcclusionTargetScene(
                                    occlusionInteractor.showWhenLockedActivityInfo.value,
                                    occlusionInteractor.occlusionState.value,
                                ) != null
                            } else {
                                val dreamingNotDozing = keyguardInteractor.isDreamingNotDozing.value
                                val isOccluded = occlusionInteractor.isKeyguardOccluded.value
                                dreamingNotDozing || isOccluded
                            }

                        val needsToSwitchToLockscreen =
                            when {
                                isOccludedOrDreaming -> {
                                    // Dreaming or occluded. In this case, DreamStartable or
                                    // handleOcclusionAndDreaming will take us to Scenes.Dream or
                                    // Scenes.Occluded. There's no need to switch to
                                    // Scenes.Lockscreen.
                                    false
                                }
                                sceneInteractor.transitionState.currentScene == Scenes.Communal -> {
                                    // If on Communal (e.g. Glanceable Hub), we should remain there
                                    // when locking the device.
                                    false
                                }
                                else -> true
                            }

                        if (needsToSwitchToLockscreen) {
                            // If keyguard was re-enabled, show instantly for security purposes.
                            switchToScene(
                                Scenes.Lockscreen,
                                "Not dreaming/occluded, and $reason",
                                instantlySnapScenes =
                                    (reason == ShowWhileAwakeReason.KEYGUARD_REENABLED),
                            )
                        }
                    }
                }
        }
    }

    fun switchToScene(
        targetSceneKey: SceneKey,
        loggingReason: String,
        transitionKey: TransitionKey? = null,
        keyguardState: KeyguardState? = null,
        freezeAndAnimateToCurrentState: Boolean = false,
        hideOverlays: HideOverlayCommand = HideOverlayCommand.HideAll,
        instantlySnapScenes: Boolean = false,
        forDoubleTapPowerGesture: Boolean = false,
    ) {
        if (instantlySnapScenes) {
            if (forDoubleTapPowerGesture) {
                // Special case to skip validation, since unlock flows may not emit by the time the
                // scene transition starts.
                sceneInteractor.snapToGoneForUnlockedPowerLaunchGesture(
                    keyguardState = keyguardState,
                    loggingReason = loggingReason,
                    hideOverlays = hideOverlays,
                )
            } else {
                sceneInteractor.snapToScene(
                    toScene = targetSceneKey,
                    keyguardState = keyguardState,
                    loggingReason = loggingReason,
                    hideOverlays = hideOverlays,
                )
            }
        } else {
            sceneInteractor.changeScene(
                toScene = targetSceneKey,
                loggingReason = loggingReason,
                transitionKey = transitionKey,
                keyguardState = keyguardState,
                forceSettleToTargetScene = freezeAndAnimateToCurrentState,
                hideOverlays = hideOverlays,
            )
        }
    }

    /**
     * Helper to return the appropriate keyguard state given the current wakefulness of the device.
     */
    private fun getKeyguardStateForWakefulness(isAwake: Boolean): KeyguardState {
        return if (isAwake) {
            KeyguardState.LOCKSCREEN
        } else {
            keyguardInteractor.asleepKeyguardState.value
        }
    }

    /**
     * Determines the target scene based on the current occlusion and dream state, or `null` if the
     * lockscreen is no longer occluded.
     */
    private fun getOcclusionTargetScene(
        showWhenLockedActivityInfo: ShowWhenLockedActivityInfoModel,
        occlusionState: OcclusionStateModel,
    ): SceneKey? {
        // Use showWhenLocked activity info instead of OcclusionStateModel here to also handle the
        // case where the dream is showing and the device is unlocked / keyguard is not showing.
        val isDreaming = showWhenLockedActivityInfo.isDream()
        val isDreamOnTop = showWhenLockedActivityInfo.isOnTop
        val hasBeenOnTop = showWhenLockedActivityInfo.hasBeenOnTop

        return when {
            // Enter dream if it's starting (not yet on top) or currently on top. This allows
            // fast occlusion transitions (as soon as we know the dream is starting but before we
            // receive other WM occlusion signals) and fast unocclusion transitions (as soon as the
            // remote unocclusion animation clears the isOnTop boolean but before the task is
            // cleared)
            isDreaming && (!hasBeenOnTop || isDreamOnTop) -> Scenes.Dream
            occlusionState == OcclusionStateModel.APP -> Scenes.Occluded
            else -> null
        }
    }

    private fun transitionToDream() {
        val currentScene = sceneInteractor.currentScene.value
        val currentOverlays = sceneInteractor.currentOverlays.value

        if (currentScene == Scenes.Lockscreen && Overlays.Bouncer in currentOverlays) {
            switchToScene(
                targetSceneKey = Scenes.Dream,
                loggingReason = "Snap to dream behind bouncer",
                hideOverlays = HideOverlayCommand.HideNone,
                instantlySnapScenes = true,
            )
            sceneInteractor.hideOverlay(
                overlay = Overlays.Bouncer,
                loggingReason = "Hiding bouncer to reveal dream",
            )
        } else {
            switchToScene(targetSceneKey = Scenes.Dream, loggingReason = "Dream started")
        }
    }

    private fun handleUnocclude(backScene: SceneKey?, isAwake: Boolean) {
        val currentScene = sceneInteractor.currentSceneAsState
        val currentOverlays = sceneInteractor.currentOverlaysAsState
        val isDream = currentScene == Scenes.Dream
        val isOccluded = currentScene == Scenes.Occluded
        val canTransitionToGone =
            wakeDirectlyToGoneInteractor.canWakeDirectlyToGone.value ||
                deviceEntryInteractor.isDeviceEntered.value

        if (isDream || isOccluded) {
            val targetScene =
                when {
                    canTransitionToGone -> Scenes.Gone
                    backScene == Scenes.Communal -> Scenes.Communal
                    else -> Scenes.Lockscreen
                }

            val instantlySnapScenes = Overlays.Bouncer in currentOverlays
            val hideOverlays =
                if (instantlySnapScenes) {
                    HideOverlayCommand.HideNone
                } else if (isDream && !canTransitionToGone) {
                    HideOverlayCommand.HideNone
                } else {
                    HideOverlayCommand.HideAll
                }

            switchToScene(
                targetSceneKey = targetScene,
                loggingReason = if (isDream) "Dream stopped" else "App occlusion stopped",
                instantlySnapScenes = instantlySnapScenes,
                hideOverlays = hideOverlays,
                keyguardState =
                    if (!canTransitionToGone) {
                        getKeyguardStateForWakefulness(isAwake)
                    } else {
                        null
                    },
            )
        }

        sceneBackInteractor.removeFromBackStack(
            "removing occluded and dream from backstack, if present",
            Scenes.Occluded,
            Scenes.Dream,
        )
    }

    private suspend fun repeatWhen(condition: Flow<Boolean>, block: suspend () -> Unit) {
        condition.distinctUntilChanged().collectLatest { conditionMet ->
            if (conditionMet) {
                block()
            }
        }
    }

    companion object {
        private const val TAG = "SharedSceneContainerStartableInteractor"
    }
}
