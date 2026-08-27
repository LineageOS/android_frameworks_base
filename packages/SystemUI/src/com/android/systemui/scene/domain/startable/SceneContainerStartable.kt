/*
 * Copyright 2023 The Android Open Source Project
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

package com.android.systemui.scene.domain.startable

import android.app.DreamManager
import android.app.StatusBarManager
import android.os.PowerManager
import android.os.VibrationAttributes
import android.view.SurfaceControl
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.snapshotFlow
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.keyguard.AuthInteractionProperties
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.animation.ActivityTransitionAnimator
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor
import com.android.systemui.bouncer.domain.interactor.BouncerInteractor
import com.android.systemui.classifier.FalsingCollector
import com.android.systemui.classifier.FalsingCollectorActual
import com.android.systemui.common.domain.interactor.SysUIStateDisplaysInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFaceAuthInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryHapticsInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.deviceentry.domain.interactor.DeviceUnlockedInteractor
import com.android.systemui.dump.util.asIndenting
import com.android.systemui.dump.util.printSection
import com.android.systemui.dump.util.println
import com.android.systemui.keyguard.domain.interactor.KeyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardOcclusionInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardShowWhileAwakeInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardSurfaceBehindInteractor
import com.android.systemui.keyguard.domain.interactor.ShowWhileAwakeReason
import com.android.systemui.keyguard.domain.model.OcclusionStateModel
import com.android.systemui.keyguard.shared.DriveDreamStateFromOcclusion
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.model.SceneContainerPlugin
import com.android.systemui.model.SceneContainerPluginImpl
import com.android.systemui.model.StateChange
import com.android.systemui.model.SysUiState
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.FalsingManager.FalsingBeliefListener
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.data.model.asIterable
import com.android.systemui.scene.data.model.peek
import com.android.systemui.scene.domain.SceneFrameworkTableLog
import com.android.systemui.scene.domain.interactor.DisabledContentInteractor
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.domain.interactor.SceneBackInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.domain.interactor.SharedSceneContainerStartableInteractor
import com.android.systemui.scene.session.shared.SessionStorage
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.logger.SceneLogger
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.SceneFamilies
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeDisplaysInteractor
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.NotificationShadeWindowController
import com.android.systemui.statusbar.SysuiStatusBarStateController
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.phone.CentralSurfaces
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.kotlin.collectDirect
import com.android.systemui.util.kotlin.getOrNull
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import com.google.android.msdl.data.model.MSDLToken
import com.google.android.msdl.domain.InteractionProperties
import com.google.android.msdl.domain.MSDLPlayer
import dagger.Lazy
import java.io.PrintWriter
import java.util.Optional
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hooks up business logic that manipulates the state of the [SceneInteractor] for the system UI
 * scene container based on state from other systems.
 */
@SysUISingleton
class SceneContainerStartable
@Inject
constructor(
    // go/keep-sorted start by_regex=(?:@\S+)?\s*(?:private|internal|public)?\s*(?:val|var)?\s*(.*)
    private val activityTransitionAnimator: ActivityTransitionAnimator,
    private val alternateBouncerInteractor: AlternateBouncerInteractor,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    private val bouncerInteractor: BouncerInteractor,
    private val centralSurfacesOptLazy: Lazy<Optional<CentralSurfaces>>,
    private val deviceEntryHapticsInteractor: DeviceEntryHapticsInteractor,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val deviceProvisioningInteractor: DeviceProvisioningInteractor,
    private val deviceUnlockedInteractor: DeviceUnlockedInteractor,
    private val disabledContentInteractor: DisabledContentInteractor,
    private val dreamManager: DreamManager,
    private val faceUnlockInteractor: DeviceEntryFaceAuthInteractor,
    @FalsingCollectorActual private val falsingCollector: FalsingCollector,
    private val falsingManager: FalsingManager,
    private val headsUpInteractor: HeadsUpNotificationInteractor,
    private val keyguardEnabledInteractor: KeyguardEnabledInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    private val keyguardShowWhileAwakeInteractor: KeyguardShowWhileAwakeInteractor,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val msdlPlayer: MSDLPlayer,
    private val occlusionInteractor: KeyguardOcclusionInteractor,
    private val powerInteractor: PowerInteractor,
    private val sceneBackInteractor: SceneBackInteractor,
    private val sceneInteractor: LegacySceneInteractor,
    private val sceneLogger: SceneLogger,
    private val selectedUserInteractor: SelectedUserInteractor,
    shadeDisplaysInteractor: Lazy<ShadeDisplaysInteractor>,
    private val shadeInteractor: ShadeInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val shadeSessionStorage: SessionStorage,
    private val sharedSceneContainerInteractor: SharedSceneContainerStartableInteractor,
    private val statusBarStateController: SysuiStatusBarStateController,
    private val surfaceBehindInteractor: KeyguardSurfaceBehindInteractor,
    private val sysuiStateInteractor: SysUIStateDisplaysInteractor,
    @SceneFrameworkTableLog private val tableLogBuffer: TableLogBuffer,
    private val windowController: NotificationShadeWindowController,
    // go/keep-sorted end
) : CoreStartable {
    private val centralSurfaces: CentralSurfaces?
        get() = centralSurfacesOptLazy.get().getOrNull()

    private val authInteractionProperties = AuthInteractionProperties()
    private val hardwareVibrationAttributes =
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK)

    private val shadePendingDisplayId: Flow<Int> = shadeDisplaysInteractor.get().pendingDisplayId

    override fun start() {
        if (SceneContainerFlag.isEnabled) {
            applicationScope.launch { sceneLogger.activate() }
            sceneLogger.logFrameworkEnabled(isEnabled = true)
            applicationScope.launch { hydrateTableLogBuffer() }
            sharedSceneContainerInteractor.maybeShowLockscreenOnStart()
            hydrateVisibility()
            automaticallySwitchScenes()
            hydrateSystemUiState()
            collectFalsingSignals()
            respondToFalsingDetections()
            hydrateInteractionState()
            handleBouncerOverscroll()
            if (DriveDreamStateFromOcclusion.isEnabled) {
                sharedSceneContainerInteractor.handleOcclusionAndDreaming(applicationScope)
            } else {
                sharedSceneContainerInteractor.handleOcclusion(applicationScope)
            }
            handleDeviceEntryHapticsWhileDeviceNotGone()
            hydrateWindowController()
            hydrateBackStack()
            resetShadeSessions()
            sharedSceneContainerInteractor.handleKeyguardEnabledness(applicationScope)
            sharedSceneContainerInteractor.notifyKeyguardDismissCancelledCallbacks(applicationScope)
            hydrateActivityTransitionAnimationState()
            sharedSceneContainerInteractor.lockWhenDeviceBecomesUntrusted(applicationScope)
            sharedSceneContainerInteractor.lockWhenKeyguardShowWhenAwake(applicationScope)
            showDismissibleKeyguardWhenFolded()
            wakeFromDozingOnContentChange()
            hydrateLockScreenUserManager()
        } else {
            sceneLogger.logFrameworkEnabled(isEnabled = false)
        }
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        with(pw.asIndenting()) {
            printSection("SceneContainerFlag") {
                printSection("Framework availability") {
                    println("isEnabled", SceneContainerFlag.isEnabled)
                    println("isEnabledOnVariant", SceneContainerFlag.isEnabledOnVariant)
                }

                if (!SceneContainerFlag.isEnabled) {
                    return
                }

                printSection("Framework state") {
                    sceneInteractor.dump(this)
                    println("backStack", sceneBackInteractor.backStack.value)
                    println("shadeMode", shadeModeInteractor.shadeMode)
                }

                printSection("Authentication state") {
                    println("isKeyguardEnabled", keyguardEnabledInteractor.isKeyguardEnabled.value)
                    println(
                        "isUnlocked",
                        deviceUnlockedInteractor.deviceUnlockStatus.value.isUnlocked,
                    )
                    println("isDeviceEntered", deviceEntryInteractor.isDeviceEntered.value)
                    println(
                        "isFaceAuthEnabledAndEnrolled",
                        faceUnlockInteractor.isFaceAuthEnabledAndEnrolled(),
                    )
                    println("canSwipeToEnter", deviceEntryInteractor.canSwipeToEnter.value)
                }

                printSection("Power state") {
                    println(
                        "detailedWakefulness",
                        powerInteractor.detailedWakefulness.value.internalWakefulnessState,
                    )
                    println("isDozing", keyguardInteractor.isDozing.value)
                    println("isAodAvailable", keyguardInteractor.isAodAvailable.value)
                    println("isInteractive", powerInteractor.isInteractive.value)
                }

                printSection("Other") {
                    println(
                        "isDeviceProvisioned",
                        deviceProvisioningInteractor.isDeviceProvisioned(),
                    )
                }
            }
        }
    }

    private suspend fun hydrateTableLogBuffer() {
        coroutineScope {
            launch { sceneInteractor.hydrateTableLogBuffer(tableLogBuffer) }
            launch { keyguardEnabledInteractor.hydrateTableLogBuffer(tableLogBuffer) }
            launch { faceUnlockInteractor.hydrateTableLogBuffer(tableLogBuffer) }
            launch { powerInteractor.hydrateTableLogBuffer(tableLogBuffer) }
            launch { keyguardInteractor.hydrateTableLogBuffer(tableLogBuffer) }
            launch { deviceProvisioningInteractor.hydrateTableLogBuffer(tableLogBuffer) }
            launch { occlusionInteractor.hydrateTableLogBuffer(tableLogBuffer) }
        }
    }

    private fun resetShadeSessions() {
        applicationScope.launch {
            combine(
                    sceneBackInteractor.backStack
                        // We are in a session if either Shade or QuickSettings is on the back stack
                        .map { backStack ->
                            backStack.asIterable().any {
                                // TODO(b/356596436): Include overlays in the back stack as well.
                                it == Scenes.Shade || it == Scenes.QuickSettings
                            }
                        }
                        .distinctUntilChanged(),
                    // We are also in a session if either Notifications Shade or QuickSettings Shade
                    // is currently shown (whether idle or animating).
                    shadeInteractor.isAnyExpanded,
                ) { inBackStack, isShadeShown ->
                    inBackStack || isShadeShown
                }
                // Once a session has ended, clear the session storage.
                .filter { inSession -> !inSession }
                .collect { shadeSessionStorage.clear() }
        }
    }

    private fun <T> CoroutineScope.reportEvents(
        from: Flow<T>,
        eventBuilder: (T) -> SceneInteractor.Event,
    ) {
        launch { from.collect { sceneInteractor.handleEvent(eventBuilder(it)) } }
    }

    /**
     * Updates states in [SceneInteractor] that it needs to calculate the visibility of the scene
     * container.
     */
    private fun hydrateVisibility() {
        applicationScope.launch {
            coroutineScope {
                reportEvents(deviceProvisioningInteractor.isDeviceProvisioned) {
                    SceneInteractor.Event.DeviceProvisioningChange(it)
                }

                reportEvents(deviceUnlockedInteractor.deviceUnlockStatus) {
                    SceneInteractor.Event.DeviceUnlockChange(it.isUnlocked)
                }

                reportEvents(headsUpInteractor.isHeadsUpOrAnimatingAway) {
                    SceneInteractor.Event.HeadsUpNotificationVisibilityChange(it)
                }

                reportEvents(alternateBouncerInteractor.isVisible) {
                    SceneInteractor.Event.AlternateBouncerVisibilityChange(it)
                }

                reportEvents(surfaceBehindInteractor.isAnimatingSurface) {
                    SceneInteractor.Event.SurfaceBehindAnimationChange(it)
                }
            }
        }
    }

    /** Switches between scenes based on ever-changing application state. */
    private fun automaticallySwitchScenes() {
        handleBouncerImeVisibility()
        sharedSceneContainerInteractor.handleBouncerHiding(applicationScope)
        sharedSceneContainerInteractor.handleRestrictedMode(applicationScope)
        sharedSceneContainerInteractor.handlePlatformManagedSimPin(applicationScope)
        sharedSceneContainerInteractor.handleDeviceEntry()
        sharedSceneContainerInteractor.handlePowerState(applicationScope)
        handleDisableFlags()
        handleUserSwitching()
        handleUserSwitchingOverlays()
    }

    private fun handleBouncerImeVisibility() {
        applicationScope.launch {
            // TODO (b/308001302): Move this to a bouncer specific interactor.
            bouncerInteractor.onImeHiddenByUser.collectDirect {
                sceneInteractor.hideOverlay(
                    overlay = Overlays.Bouncer,
                    loggingReason = "IME hidden.",
                )
            }
        }
    }

    private fun handleDisableFlags() {
        applicationScope.launch {
            launch {
                sceneInteractor.currentScene.collectLatest { currentScene ->
                    disabledContentInteractor.repeatWhenDisabled(currentScene) {
                        sharedSceneContainerInteractor.switchToScene(
                            targetSceneKey = SceneFamilies.Home,
                            loggingReason =
                                "Current scene ${currentScene.debugName} became" + " disabled",
                        )
                    }
                }
            }

            launch {
                sceneInteractor.currentOverlays.collectLatest { overlays ->
                    overlays.forEach { overlay ->
                        launch {
                            disabledContentInteractor.repeatWhenDisabled(overlay) {
                                sceneInteractor.hideOverlay(
                                    overlay = overlay,
                                    loggingReason =
                                        "Overlay ${overlay.debugName} became" + " disabled",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleUserSwitching() {
        applicationScope.launch {
            sceneInteractor.currentScene.collect { currentScene ->
                // TODO(b/530129410): Adjust the condition below to only switch to the UserSelection
                // scene when the device is in HSU mode and is currently running as user 0. When we
                // do this, add unit tests to verify that this transition happens when it should.
                if (Flags.enableHsumLoginScreenInSysui() && currentScene != Scenes.UserSelection) {
                    sharedSceneContainerInteractor.switchToScene(
                        targetSceneKey = Scenes.UserSelection,
                        loggingReason = "User is headless system user",
                        instantlySnapScenes = true,
                    )
                }
            }
        }
    }

    private fun handleUserSwitchingOverlays() {
        applicationScope.launch {
            selectedUserInteractor.isUserSwitching
                .filter { it }
                .collect {
                    sceneInteractor.instantlyHideOverlay(
                        overlay = Overlays.QuickSettingsShade,
                        loggingReason = "User switch in progress",
                    )
                    sceneInteractor.instantlyHideOverlay(
                        overlay = Overlays.NotificationsShade,
                        loggingReason = "User switch in progress",
                    )
                }
        }
    }

    private fun handleDeviceEntryHapticsWhileDeviceNotGone() {
        applicationScope.launch {
            sceneInteractor.currentScene.collectLatest { currentScene ->
                // Only check for haptics signals before device is entered.
                if (currentScene != Scenes.Gone) {
                    coroutineScope {
                        launch {
                            deviceEntryHapticsInteractor.playSuccessHapticOnDeviceEntry.collect {
                                currentScene ->
                                val playAudio = deviceEntryHapticsInteractor.isEntrySoundEnabled()
                                if (
                                    Flags.useMultisensoryManagerFeedback() &&
                                        android.os.multisensory.Flags.enableMultisensoryFeedback()
                                ) {
                                    msdlPlayer.playToken(
                                        MSDLToken.UNLOCK,
                                        InteractionProperties.SoundControlProperties(
                                            playAudio,
                                            vibrationAttributes = hardwareVibrationAttributes,
                                        ),
                                    )
                                } else {
                                    msdlPlayer.playToken(
                                        MSDLToken.UNLOCK,
                                        authInteractionProperties,
                                    )
                                }
                            }
                        }

                        launch {
                            deviceEntryHapticsInteractor.playErrorHaptic.collect { currentScene ->
                                msdlPlayer.playToken(MSDLToken.FAILURE, authInteractionProperties)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Keeps [SysUiState] up-to-date. */
    private fun hydrateSystemUiState() {
        applicationScope.launch {
            combine(
                    sceneInteractor.transitionStateFlow
                        .mapNotNull { it as? ObservableTransitionState.Idle }
                        .distinctUntilChanged(),
                    sceneInteractor.isVisibleFlow,
                    shadePendingDisplayId,
                    sceneBackInteractor.backStack,
                    shadeModeInteractor.shadeModeFlow,
                ) { idleState, isVisible, displayId, backStack, shadeMode ->
                    displayId to
                        SceneContainerPlugin.SceneContainerPluginState(
                            scene = idleState.currentScene,
                            sceneBehind = backStack.peek(),
                            overlays = idleState.currentOverlays,
                            isVisible = isVisible,
                            shadeMode = shadeMode,
                        )
                }
                .map { (displayId, sceneContainerPluginState) ->
                    displayId to
                        SceneContainerPluginImpl.EvaluatorByFlag.map { (flag, evaluator) ->
                            flag to evaluator(sceneContainerPluginState)
                        }
                }
                .distinctUntilChanged()
                .collect { (displayId: Int, flagMap: List<Pair<Long, Boolean>>) ->
                    sysuiStateInteractor.setFlagsExclusivelyToDisplay(
                        targetDisplayId = displayId,
                        stateChanges = StateChange.from(flagMap),
                    )
                }
        }
    }

    private fun hydrateWindowController() {
        applicationScope.launch {
            sceneInteractor.transitionStateFlow
                .map {
                    !it.isIdle(Scenes.Gone) ||
                        // We must be idle on Gone here, so we check if the overlays are empty.
                        (it is ObservableTransitionState.Idle && it.currentOverlays.isNotEmpty())
                }
                .distinctUntilChanged()
                .collect { windowController.setNotificationShadeFocusable(it) }
        }

        applicationScope.launch {
            combine(
                    deviceEntryInteractor.isDeviceEntered,
                    sceneInteractor.transitionStateFlow,
                    ::Pair,
                )
                .map { (isDeviceEntered, transitionState) ->
                    !isDeviceEntered ||
                        transitionState.isTransitioningSets(
                            from =
                                setOf(
                                    Scenes.Lockscreen,
                                    Scenes.Communal,
                                    Scenes.Occluded,
                                    Overlays.Bouncer,
                                    Scenes.Supervision,
                                ),
                            to = setOf(Scenes.Gone),
                        )
                }
                .distinctUntilChanged()
                .collect { windowController.setKeyguardShowing(it) }
        }

        applicationScope.launch {
            occlusionInteractor.isKeyguardOccluded.collect { isKeyguardOccluded ->
                windowController.setKeyguardOccluded(isKeyguardOccluded)
            }
        }
    }

    /** Collects and reports signals into the falsing system. */
    private fun collectFalsingSignals() {
        applicationScope.launch {
            deviceEntryInteractor.isDeviceEntered.collect { isLockscreenDismissed ->
                if (isLockscreenDismissed) {
                    falsingCollector.onSuccessfulUnlock()
                }
            }
        }

        applicationScope.launch {
            keyguardInteractor.isDozing.collect { isDozing ->
                falsingCollector.setShowingAod(isDozing)
            }
        }

        applicationScope.launch {
            powerInteractor.detailedWakefulness
                .distinctUntilChangedBy { it.isAwake() }
                .collect { wakefulness ->
                    when {
                        wakefulness.isAwakeFromTouch() -> falsingCollector.onScreenOnFromTouch()
                        wakefulness.isAwake() -> falsingCollector.onScreenTurningOn()
                        wakefulness.isAsleep() -> falsingCollector.onScreenOff()
                    }
                }
        }

        applicationScope.launch {
            sceneInteractor.currentOverlays
                .map { Overlays.Bouncer in it }
                .distinctUntilChanged()
                .collect { switchedToBouncerOverlay ->
                    if (switchedToBouncerOverlay) {
                        falsingCollector.onBouncerShown()
                    } else {
                        falsingCollector.onBouncerHidden()
                    }
                }
        }
    }

    /** Switches to the lockscreen when falsing is detected. */
    private fun respondToFalsingDetections() {
        applicationScope.launch {
            conflatedCallbackFlow {
                    val listener = FalsingBeliefListener { trySend(Unit) }
                    falsingManager.addFalsingBeliefListener(listener)
                    awaitClose { falsingManager.removeFalsingBeliefListener(listener) }
                }
                .collect {
                    val isOccludedOrDreaming =
                        if (DriveDreamStateFromOcclusion.isEnabled) {
                            occlusionInteractor.occlusionState.value != OcclusionStateModel.NONE ||
                                occlusionInteractor.showWhenLockedActivityInfo.value.isDream()
                        } else {
                            occlusionInteractor.isKeyguardOccluded.value ||
                                keyguardInteractor.isDreaming.value
                        }
                    if (!isOccludedOrDreaming) {
                        sharedSceneContainerInteractor.switchToScene(
                            targetSceneKey = Scenes.Lockscreen,
                            loggingReason = "Falsing detected",
                        )
                    }
                }
        }
    }

    /** Keeps the interaction state of [CentralSurfaces] up-to-date. */
    private fun hydrateInteractionState() {
        applicationScope.launch {
            deviceUnlockedInteractor.deviceUnlockStatus
                .map { !it.isUnlocked }
                .flatMapLatest { isDeviceLocked ->
                    if (isDeviceLocked) {
                        sceneInteractor.transitionStateFlow
                            .mapNotNull { it as? ObservableTransitionState.Idle }
                            .map { it.currentScene to it.currentOverlays }
                            .distinctUntilChanged()
                            .map { (currentScene, currentOverlays) ->
                                when {
                                    // When locked, showing the lockscreen scene should be reported
                                    // as "interacting" while showing other scenes should report as
                                    // "not interacting".
                                    //
                                    // This is done here in order to match the legacy
                                    // implementation. The real reason why is lost to lore and myth.
                                    Overlays.NotificationsShade in currentOverlays -> false
                                    Overlays.QuickSettingsShade in currentOverlays -> null
                                    Overlays.Bouncer in currentOverlays -> false
                                    currentScene == Scenes.Lockscreen -> true
                                    currentScene == Scenes.Shade -> false
                                    else -> null
                                }
                            }
                    } else {
                        flowOf(null)
                    }
                }
                .collect { isInteractingOrNull ->
                    isInteractingOrNull?.let { isInteracting ->
                        centralSurfaces?.setInteracting(
                            StatusBarManager.WINDOW_STATUS_BAR,
                            isInteracting,
                        )
                    }
                }
        }
    }

    private fun handleBouncerOverscroll() {
        applicationScope.launch {
            sceneInteractor.transitionStateFlow
                // Only consider transitions.
                .filterIsInstance<ObservableTransitionState.Transition>()
                // Only consider user-initiated (e.g. drags) that go from bouncer to lockscreen.
                .filter { transition ->
                    transition.fromContent == Overlays.Bouncer &&
                        transition.toContent == Scenes.Lockscreen &&
                        transition.isInitiatedByUserInput
                }
                .flatMapLatest { it.progress }
                // Figure out the direction of scrolling.
                .map { progress ->
                    when {
                        progress > 0 -> 1
                        progress < 0 -> -1
                        else -> 0
                    }
                }
                .distinctUntilChanged()
                // Only consider negative scrolling, AKA overscroll.
                .filter { it == -1 }
                .collect { faceUnlockInteractor.onSwipeUpOnBouncer() }
        }
    }

    private fun hydrateBackStack() {
        applicationScope.launch {
            sceneInteractor.currentScene.pairwise().collect { (from, to) ->
                sceneBackInteractor.onSceneChange(from = from, to = to)
                if (
                    to == Scenes.Shade &&
                        statusBarStateController.leaveOpenOnKeyguardHide() &&
                        !deviceEntryInteractor.isAuthenticationRequired()
                ) {
                    sceneBackInteractor.replaceLockscreenSceneOnBackStack(
                        reason =
                            "onSceneChange to Shade in an unlocked state with a pending request" +
                                " to show shade on keyguard hide (leaveOpenOnKeyguardHide=true)"
                    )
                } else if (
                    from == Scenes.Gone && to == Scenes.Dream && isDreamingAndNotInPreviewMode()
                ) {
                    // [DreamManager.isDreaming] will return false if the user is previewing a
                    // dream, in which case we want to leave Gone on the back stack. Otherwise,
                    // Dream is a keyguard scene, and [KeyguardWakeDirectlyToGoneInteractor] will
                    // determine if the user can go back to Gone when finished Dream.
                    sceneBackInteractor.replaceGoneSceneOnBackStack(
                        "removing gone from backstack on dream start"
                    )
                }
            }
        }
    }

    /**
     * Wires the scene framework to activity transition animations that originate from anywhere. A
     * subset of these may actually originate from UI inside one of the scenes in the framework.
     *
     * Telling the scene framework about ongoing activity transition animations is critical so the
     * scene framework doesn't make its scene container invisible during a transition.
     *
     * As it turns out, making the scene container view invisible during a transition animation
     * disrupts the animation and causes interaction jank CUJ tracking to ignore reports of the CUJ
     * ending or being canceled.
     */
    private fun hydrateActivityTransitionAnimationState() {
        activityTransitionAnimator.addListener(
            object : ActivityTransitionAnimator.Listener {
                override fun onTransitionAnimationStart() {
                    sceneInteractor.onTransitionAnimationStart()
                }

                override fun onTransitionAnimationEnd(transaction: SurfaceControl.Transaction) {
                    sceneInteractor.onTransitionAnimationEnd()
                }
            }
        )
    }

    /**
     * Handles showing the keyguard (but *not* locking) when a foldable device is folded when the
     * "swipe up to continue using apps on fold" (or whatever that setting is currently called) is
     * enabled.
     *
     * This should only happen if we're enabled, and unlike other reasons for showing keyguard while
     * it's disabled, should not cause us to re-show keyguard when it's re-enabled if it was
     * disabled when this request came in (since this wasn't explicitly a request to secure the
     * device).
     */
    private fun showDismissibleKeyguardWhenFolded() {
        applicationScope.launch {
            keyguardShowWhileAwakeInteractor.showWhileAwakeEvents
                .filter { it == ShowWhileAwakeReason.FOLDED_WITH_SWIPE_UP_TO_CONTINUE }
                .collect {
                    if (
                        !occlusionInteractor.isKeyguardOccluded.value &&
                            deviceProvisioningInteractor.isDeviceProvisioned()
                    ) {
                        sharedSceneContainerInteractor.switchToScene(
                            Scenes.Lockscreen,
                            "folded with swipe up to continue",
                        )
                    }
                }
        }
    }

    /**
     * Wake up the device if we're dozing and no longer displaying the lockscreen Scene. This
     * includes both Scene and Overlay transitions.
     */
    private fun wakeFromDozingOnContentChange() {
        applicationScope.launch {
            launch {
                sceneInteractor.transitionStateFlow
                    .filter {
                        it.isTransitioning(from = Scenes.Lockscreen) ||
                            !it.isIdle(Scenes.Lockscreen)
                    }
                    .distinctUntilChanged()
                    .collect {
                        powerInteractor.wakeUpIfDozing(
                            "Wake-up from dozing. Transitioning away from Scenes.Lockscreen",
                            PowerManager.WAKE_REASON_GESTURE,
                        )
                    }
            }
        }
    }

    @VisibleForTesting
    fun hydrateLockScreenUserManager() {
        applicationScope.launch {
            deviceUnlockedInteractor.deviceUnlockStatus
                .distinctUntilChanged { old, new -> old.isUnlocked == new.isUnlocked }
                .collectLatest { unlockStatus ->
                    if (unlockStatus.isUnlocked) {
                        // If the device has just become unlocked and keyguard will be going away,
                        // wait for transition to complete before notifying Notifications to avoid
                        // a flicker during the unlock animation: b/454362854.
                        if (unlockStatus.deviceUnlockSource?.dismissesLockscreen == true) {
                            snapshotFlow { !onOrLeavingKeyguard() || onNotifShadeOverlay() }
                                .first { it }
                        }
                    }
                    // If the device has just become locked, notify Notifications so they can make
                    // sure redaction is immediately applied: b/440335509.
                    lockscreenUserManager.updatePublicMode()
                }
        }
    }

    /**
     * Returns `true` if currently on the keyguard (defined as the `Lockscreen` scene or `Bouncer`
     * overlay), or if leaving the keyguard; `false` otherwise.
     */
    private fun onOrLeavingKeyguard(): Boolean {
        return with(sceneInteractor.transitionState) {
            isIdle(Scenes.Lockscreen) ||
                isTransitioning(from = Scenes.Lockscreen) ||
                isIdle(Overlays.Bouncer) ||
                isTransitioning(from = Overlays.Bouncer)
        }
    }

    private fun onNotifShadeOverlay() =
        with(sceneInteractor.transitionState) {
            Overlays.NotificationsShade in currentOverlays &&
                !isTransitioning(from = Overlays.NotificationsShade)
        }

    private suspend fun isDreamingAndNotInPreviewMode(): Boolean {
        return withContext(backgroundDispatcher) { dreamManager.isDreaming() }
    }

    companion object {
        private const val TAG = "SceneContainerStartable"
    }
}
