/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.deviceentry.data.repository

import android.app.StatusBarManager
import android.hardware.face.FaceManager
import android.os.CancellationSignal
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.app.tracing.traceSection
import com.android.internal.logging.InstanceId
import com.android.internal.logging.UiEventLogger
import com.android.systemui.Dumpable
import com.android.systemui.Flags
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.deviceentry.shared.FaceAuthUiEvent
import com.android.systemui.deviceentry.shared.model.AcquiredFaceAuthenticationStatus
import com.android.systemui.deviceentry.shared.model.ErrorFaceAuthenticationStatus
import com.android.systemui.deviceentry.shared.model.FaceAuthenticationStatus
import com.android.systemui.deviceentry.shared.model.FaceDetectionStatus
import com.android.systemui.deviceentry.shared.model.FailedFaceAuthenticationStatus
import com.android.systemui.deviceentry.shared.model.HelpFaceAuthenticationStatus
import com.android.systemui.deviceentry.shared.model.SuccessFaceAuthenticationStatus
import com.android.systemui.display.domain.interactor.DisplayStateInteractor
import com.android.systemui.dump.DumpManager
import com.android.systemui.keyguard.data.repository.BiometricSettingsRepository
import com.android.systemui.keyguard.data.repository.BiometricType
import com.android.systemui.keyguard.data.repository.DeviceEntryFingerprintAuthRepository
import com.android.systemui.keyguard.data.repository.FaceAuthTableLog
import com.android.systemui.keyguard.data.repository.FaceDetectTableLog
import com.android.systemui.keyguard.data.repository.KeyguardRepository
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.Edge
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.StatusBarState
import com.android.systemui.keyguard.shared.model.SysUiFaceAuthenticateOptions
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.log.FaceAuthenticationLogger
import com.android.systemui.log.SessionTracker
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.phone.KeyguardBypassController
import com.android.systemui.user.data.model.SelectionStatus
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import com.google.errorprone.annotations.CompileTimeConstant
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * API to run face authentication and detection for device entry / on keyguard (as opposed to the
 * biometric prompt).
 */
interface DeviceEntryFaceAuthRepository {
    /** Provide the current face authentication state for device entry. */
    val isCurrentUserAuthenticated: StateFlow<Boolean>

    /** Whether face auth can run at this point. */
    val canRunFaceAuth: StateFlow<Boolean>

    /** Provide the current status of face authentication. */
    val authenticationStatus: Flow<FaceAuthenticationStatus>

    /** Provide the current status of face detection. */
    val detectionStatus: Flow<FaceDetectionStatus>

    /** Current state of whether face authentication is locked out or not. */
    val isLockedOut: StateFlow<Boolean>

    /** Current state of whether face authentication is running. */
    val isAuthRunning: StateFlow<Boolean>

    /** Current state of whether face detection is running. */
    val isDetectRunning: StateFlow<Boolean>

    /** Whether bypass is currently enabled */
    val isBypassEnabled: StateFlow<Boolean>

    /** Set whether face authentication should be locked out or not */
    fun setLockedOut(isLockedOut: Boolean)

    /**
     * Request face authentication or detection to be run.
     *
     * [uiEvent] provided should be logged whenever face authentication runs. Invocation should be
     * ignored if face authentication is already running. Results should be propagated through
     * [authenticationStatus]
     *
     * Run only face detection when [fallbackToDetection] is true and [canRunFaceAuth] is false.
     *
     * Method returns immediately and the face auth request is processed as soon as possible.
     */
    fun requestAuthenticate(uiEvent: FaceAuthUiEvent, fallbackToDetection: Boolean = false)

    /** Stop currently running face authentication or detection. */
    fun cancel()

    /** Registers a listener to receive all face authentication and detection statuses. */
    fun registerListener(listener: FaceAuthRepositoryListener)

    /** Unregisters a previously registered listener. */
    fun unregisterListener(listener: FaceAuthRepositoryListener)

    /**
     * Defines an interface for classes that can be notified about face authentication and/or
     * detection updates.
     */
    interface FaceAuthRepositoryListener {
        /** Notifies that the face authentication status has changed */
        fun onAuthenticationStatusChanged(status: FaceAuthenticationStatus) = Unit

        /** Notifies that the face detection status has changed */
        fun onDetectionStatusChanged(status: FaceDetectionStatus) = Unit
    }
}

private data class AuthenticationRequest(
    val uiEvent: FaceAuthUiEvent,
    val fallbackToDetection: Boolean,
)

@SysUISingleton
class DeviceEntryFaceAuthRepositoryImpl
@Inject
constructor(
    private val faceManager: FaceManager? = null,
    private val userRepository: UserRepository,
    private val keyguardBypassController: KeyguardBypassController? = null,
    @Application private val applicationScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Background private val backgroundExecutor: Executor,
    private val sessionTracker: SessionTracker,
    private val uiEventsLogger: UiEventLogger,
    private val faceAuthLogger: FaceAuthenticationLogger,
    private val biometricSettingsRepository: BiometricSettingsRepository,
    private val deviceEntryFingerprintAuthRepository: DeviceEntryFingerprintAuthRepository,
    private val keyguardRepository: KeyguardRepository,
    private val powerInteractor: PowerInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    private val alternateBouncerInteractor: AlternateBouncerInteractor,
    private val sceneInteractor: dagger.Lazy<LegacySceneInteractor>,
    @FaceDetectTableLog private val faceDetectLog: TableLogBuffer,
    @FaceAuthTableLog private val faceAuthLog: TableLogBuffer,
    private val keyguardTransitionInteractor: KeyguardTransitionInteractor,
    private val displayStateInteractor: DisplayStateInteractor,
    dumpManager: DumpManager,
    @Main private val snapshotFlowBuilder: SnapshotFlowBuilder,
) : DeviceEntryFaceAuthRepository, Dumpable {
    private val listeners = mutableSetOf<DeviceEntryFaceAuthRepository.FaceAuthRepositoryListener>()
    private var authCancellationSignal: CancellationSignal? = null
    private var detectCancellationSignal: CancellationSignal? = null
    private var retryCount = 0

    private var pendingAuthenticateRequest = MutableStateFlow<AuthenticationRequest?>(null)

    private var cancelNotReceivedHandlerJob: Job? = null
    private var halErrorRetryJob: Job? = null

    private val _authenticationStatus: MutableStateFlow<FaceAuthenticationStatus?> =
        MutableStateFlow(null)

    /**
     * A stream of [FaceAuthenticationStatus] updates representing the progress (acquired/help) and
     * results (fail/error/success) of face authentication attempts.
     */
    override val authenticationStatus: Flow<FaceAuthenticationStatus> =
        if (Flags.faceAuthAvoidDroppedStatuses()) {
            callbackFlow {
                val listener =
                    object : DeviceEntryFaceAuthRepository.FaceAuthRepositoryListener {
                        override fun onAuthenticationStatusChanged(
                            status: FaceAuthenticationStatus
                        ) {
                            trySendWithFailureLogging(status, "face auth status update")
                        }
                    }
                registerListener(listener)
                awaitClose { unregisterListener(listener) }
            }
        } else {
            _authenticationStatus.filterNotNull()
        }
    private val _detectionStatus = MutableStateFlow<FaceDetectionStatus?>(null)

    /**
     * A stream of [FaceDetectionStatus] updates representing the successful result of a face
     * detection attempt.
     *
     * When [Flags.faceAuthAvoidDroppedStatuses] is enabled, this flow is backed by a channel via
     * `receiveAsFlow()`. Because of this, **this flow supports only a single consumer**. Attempting
     * to collect from this flow concurrently from multiple places will result in an
     * [IllegalStateException].
     */
    override val detectionStatus: Flow<FaceDetectionStatus> =
        if (Flags.faceAuthAvoidDroppedStatuses()) {
            callbackFlow {
                val listener =
                    object : DeviceEntryFaceAuthRepository.FaceAuthRepositoryListener {
                        override fun onDetectionStatusChanged(status: FaceDetectionStatus) {
                            trySendWithFailureLogging(status, "face detect update")
                        }
                    }
                registerListener(listener)
                awaitClose { unregisterListener(listener) }
            }
        } else {
            _detectionStatus.filterNotNull()
        }

    private val _isLockedOut = MutableStateFlow(false)
    override val isLockedOut: StateFlow<Boolean> = _isLockedOut

    val isDetectionSupported =
        faceManager?.sensorPropertiesInternal?.firstOrNull()?.supportsFaceDetection ?: false

    private val _isAuthRunning = MutableStateFlow(false)
    override val isAuthRunning: StateFlow<Boolean>
        get() = _isAuthRunning

    private val _isDetectRunning = MutableStateFlow(false)
    override val isDetectRunning: StateFlow<Boolean> = _isDetectRunning

    private val keyguardSessionId: InstanceId?
        get() = sessionTracker.getSessionId(StatusBarManager.SESSION_KEYGUARD)

    override val canRunFaceAuth: StateFlow<Boolean>

    private val canRunDetection: StateFlow<Boolean>

    private val _isCurrentUserAuthenticated = MutableStateFlow(false)
    override val isCurrentUserAuthenticated: StateFlow<Boolean> = _isCurrentUserAuthenticated

    private var cancellationInProgress = MutableStateFlow(false)

    override val isBypassEnabled: StateFlow<Boolean> =
        (keyguardBypassController?.let {
                conflatedCallbackFlow {
                    val callback =
                        object : KeyguardBypassController.OnBypassStateChangedListener {
                            override fun onBypassStateChanged(isEnabled: Boolean) {
                                trySendWithFailureLogging(isEnabled, TAG, "BypassStateChanged")
                            }
                        }
                    it.registerOnBypassStateChangedListener(callback)
                    trySendWithFailureLogging(it.bypassEnabled, TAG, "BypassStateChanged")
                    awaitClose { it.unregisterOnBypassStateChangedListener(callback) }
                }
            } ?: flowOf(false))
            .stateIn(
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = keyguardBypassController?.isBypassEnabled() ?: false,
            )

    override fun setLockedOut(isLockedOut: Boolean) {
        _isLockedOut.value = isLockedOut
    }

    private val faceLockoutResetCallback =
        object : FaceManager.LockoutResetCallback() {
            override fun onLockoutReset(sensorId: Int) {
                _isLockedOut.value = false
            }
        }

    init {
        backgroundExecutor.execute {
            faceManager?.addLockoutResetCallback(faceLockoutResetCallback)
            faceAuthLogger.addLockoutResetCallbackDone()
        }
        dumpManager.registerCriticalDumpable("DeviceEntryFaceAuthRepositoryImpl", this)

        canRunFaceAuth =
            listOf(
                    *gatingConditionsForAuthAndDetect(),
                    Pair(isLockedOut.isFalse(), "isNotInLockOutState"),
                    Pair(
                        keyguardRepository.isKeyguardDismissible.isFalse(),
                        "keyguardIsNotDismissible",
                    ),
                    Pair(
                        biometricSettingsRepository.isFaceAuthCurrentlyAllowed,
                        "isFaceAuthCurrentlyAllowed",
                    ),
                    Pair(isCurrentUserAuthenticated.isFalse(), "faceNotAuthenticated"),
                )
                .andAllFlows("canFaceAuthRun", faceAuthLog)
                .flowOn(backgroundDispatcher)
                .stateIn(applicationScope, SharingStarted.Eagerly, false)

        // Face detection can run only when lockscreen bypass is enabled
        // & detection is supported
        //   & biometric unlock is not allowed
        //     or user is trusted by trust manager & we want to run face detect to dismiss
        // keyguard
        canRunDetection =
            listOf(
                    *gatingConditionsForAuthAndDetect(),
                    Pair(isBypassEnabled, "isBypassEnabled"),
                    Pair(
                        combine(
                            biometricSettingsRepository.isFaceAuthCurrentlyAllowed,
                            isLockedOut,
                            keyguardRepository.isKeyguardDismissible,
                        ) { faceAuthCurrentlyAllowed, isLockedOut, isKeyguardDismissible ->
                            !faceAuthCurrentlyAllowed || isLockedOut || isKeyguardDismissible
                        },
                        "faceAuthIsNotCurrentlyAllowedOrCurrentUserIsTrusted",
                    ),
                    // We don't want to run face detect if fingerprint can be used to unlock the
                    // device bc it's not possible to authenticate with FP from the bouncer (UDFPS)
                    Pair(
                        combine(isUdfps(), deviceEntryFingerprintAuthRepository.isRunning) {
                            isUdfps,
                            fingerprintAuthRunning ->
                            !(isUdfps && fingerprintAuthRunning)
                        },
                        "udfpsAuthIsNotPossibleAnymore",
                    ),
                )
                .andAllFlows("canFaceDetectRun", faceDetectLog)
                .flowOn(backgroundDispatcher)
                .stateIn(applicationScope, SharingStarted.Eagerly, false)
        observeFaceAuthGatingChecks()
        observeFaceDetectGatingChecks()
        observeFaceAuthResettingConditions()
        listenForSchedulingWatchdog()
        processPendingAuthRequests()
    }

    private fun listenForSchedulingWatchdog() {
        keyguardTransitionInteractor
            .transition(
                edge = Edge.create(to = Scenes.Gone),
                edgeWithoutSceneContainer = Edge.create(to = KeyguardState.GONE),
            )
            .filter { it.transitionState == TransitionState.FINISHED }
            .onEach {
                // We deliberately want to run this in background because scheduleWatchdog does
                // a Binder IPC.
                withContext(backgroundDispatcher) {
                    faceAuthLogger.watchdogScheduled()
                    faceManager?.scheduleWatchdog()
                }
            }
            .launchIn(applicationScope)
    }

    private fun observeFaceAuthResettingConditions() {
        // Clear auth status when keyguard done animations finished or when the user is switching
        // or device starts going to sleep.
        merge(
                powerInteractor.isAsleep,
                keyguardTransitionInteractor.isFinishedIn(
                    content = Scenes.Dream,
                    stateWithoutSceneContainer = KeyguardState.DREAMING,
                ),
                combine(
                    keyguardTransitionInteractor.isFinishedIn(
                        content = Scenes.Gone,
                        stateWithoutSceneContainer = KeyguardState.GONE,
                    ),
                    keyguardInteractor.statusBarState,
                ) { isFinishedInGoneState, statusBarState ->
                    // When the user is dragging the primary bouncer in (up) by manually scrolling
                    // up on the lockscreen, the device won't be irreversibly transitioned to GONE
                    // until the statusBarState updates to SHADE, so we check that here.
                    // Else, we could reset the face auth state too early and end up in a strange
                    // state.
                    isFinishedInGoneState && statusBarState == StatusBarState.SHADE
                },
                userRepository.selectedUser.map {
                    it.selectionStatus == SelectionStatus.SELECTION_IN_PROGRESS
                },
                biometricSettingsRepository.requiresStrongBiometricAuthForSecureLockDevice,
            )
            .flowOn(mainDispatcher) // should revoke auth ASAP in the main thread
            .onEach { anyOfThemIsTrue ->
                if (anyOfThemIsTrue) {
                    clearPendingAuthRequest("Resetting auth status")
                    _isCurrentUserAuthenticated.value = false
                    retryCount = 0
                    halErrorRetryJob?.cancel()
                }
            }
            .launchIn(applicationScope)
    }

    private fun clearPendingAuthRequest(@CompileTimeConstant loggingContext: String) {
        faceAuthLogger.clearingPendingAuthRequest(
            loggingContext,
            pendingAuthenticateRequest.value?.uiEvent,
            pendingAuthenticateRequest.value?.fallbackToDetection,
        )
        pendingAuthenticateRequest.value = null
    }

    private fun observeFaceDetectGatingChecks() {
        canRunDetection
            .onEach {
                if (!it) {
                    cancelDetection()
                }
            }
            .flowOn(mainDispatcher)
            .launchIn(applicationScope)
    }

    private fun isUdfps() =
        deviceEntryFingerprintAuthRepository.availableFpSensorType.map {
            it == BiometricType.UNDER_DISPLAY_FINGERPRINT
        }

    private fun gatingConditionsForAuthAndDetect(): Array<Pair<Flow<Boolean>, String>> {
        return arrayOf(
            Pair(
                combine(
                    displayStateInteractor.isDefaultDisplayOff,
                    keyguardTransitionInteractor.isFinishedInStateWhereWithScene(
                        KeyguardState::deviceIsAwakeInState
                    ),
                ) { defaultDisplayOff, finishedInAwakeState ->
                    !(defaultDisplayOff && finishedInAwakeState)
                },
                // this can happen if an app is requesting for screen off, the display can
                // turn off without wakefulness.isStartingToSleepOrAsleep calls
                "displayIsNotOffWhileFullyTransitionedToAwake",
            ),
            Pair(
                biometricSettingsRepository.isFaceAuthEnrolledAndEnabled,
                "isFaceAuthEnrolledAndEnabled",
            ),
            Pair(
                if (SceneContainerFlag.isEnabled) {
                    val interactor = sceneInteractor.get()
                    if (Flags.bouncerTransitionStateToSnapshotflow()) {
                        snapshotFlowBuilder.snapshotFlow {
                            val state = interactor.transitionState
                            !state.isTransitioning(to = Scenes.Gone) && !state.isIdle(Scenes.Gone)
                        }
                    } else {
                        interactor.transitionStateFlow.map {
                            !it.isTransitioning(to = Scenes.Gone) && !it.isIdle(Scenes.Gone)
                        }
                    }
                } else {
                    combine(
                        keyguardTransitionInteractor.isFinishedIn(KeyguardState.GONE),
                        keyguardTransitionInteractor.isInTransition(
                            Edge.create(to = Scenes.Gone),
                            Edge.create(to = KeyguardState.GONE),
                        ),
                    ) { finishedInGone, transitioningToGone ->
                        !finishedInGone && !transitioningToGone
                    }
                },
                "keyguardNotGoneAndNotTransitioningToGone",
            ),
            Pair(
                keyguardTransitionInteractor
                    .isInTransitionWhere(toStatePredicate = KeyguardState::deviceIsAsleepInState)
                    .isFalse(),
                "deviceNotTransitioningToAsleepState",
            ),
            Pair(
                combine(
                    keyguardInteractor.isSecureCameraActive,
                    alternateBouncerInteractor.isVisible,
                    if (SceneContainerFlag.isEnabled) {
                        val interactor = sceneInteractor.get()
                        if (Flags.bouncerTransitionStateToSnapshotflow()) {
                            snapshotFlowBuilder.snapshotFlow {
                                interactor.transitionState.isIdle(Overlays.Bouncer)
                            }
                        } else {
                            interactor.transitionStateFlow.map {
                                it.isIdle(overlay = Overlays.Bouncer)
                            }
                        }
                    } else {
                        keyguardInteractor.primaryBouncerShowing
                    },
                ) { isSecureCameraActive, alternateBouncerVisible, primaryBouncerShowing ->
                    !isSecureCameraActive || alternateBouncerVisible || primaryBouncerShowing
                },
                "secureCameraNotActiveOrAnyBouncerIsShowing",
            ),
            Pair(
                biometricSettingsRepository.isFaceAuthSupportedInCurrentPosture,
                "isFaceAuthSupportedInCurrentPosture",
            ),
            Pair(
                biometricSettingsRepository.isCurrentUserInLockdown.isFalse(),
                "userHasNotLockedDownDevice",
            ),
            Pair(
                biometricSettingsRepository.requiresPrimaryAuthForSecureLockDevice.isFalse(),
                "doesNotRequirePrimaryAuthOnBouncerForSecureLockDevice",
            ),
            Pair(keyguardRepository.isKeyguardShowing, "isKeyguardShowing"),
            Pair(
                userRepository.selectedUser.map {
                    it.selectionStatus != SelectionStatus.SELECTION_IN_PROGRESS
                },
                "userSwitchingNotInProgress",
            ),
        )
    }

    private fun observeFaceAuthGatingChecks() {
        canRunFaceAuth
            .onEach {
                faceAuthLogger.canFaceAuthRunChanged(it)
                if (!it) {
                    // Cancel currently running auth if any of the gating checks are false.
                    faceAuthLogger.cancellingFaceAuth()
                    cancel()
                }
            }
            .flowOn(mainDispatcher)
            .launchIn(applicationScope)
    }

    private val faceAuthCallback =
        object : FaceManager.AuthenticationCallback() {
            override fun onAuthenticationFailed() {
                _isCurrentUserAuthenticated.value = false
                faceAuthLogger.authenticationFailed()
                if (Flags.faceAuthAvoidDroppedStatuses()) {
                    listeners.forEach {
                        it.onAuthenticationStatusChanged(FailedFaceAuthenticationStatus())
                    }
                } else {
                    _authenticationStatus.value = FailedFaceAuthenticationStatus()
                }
                if (!_isLockedOut.value) {
                    // onAuthenticationError gets invoked before onAuthenticationFailed when the
                    // last auth attempt locks out face authentication.
                    // Skip onFaceAuthRequestCompleted in such a scenario.
                    onFaceAuthRequestCompleted()
                }
            }

            override fun onAuthenticationAcquired(acquireInfo: Int) {
                if (Flags.faceAuthAvoidDroppedStatuses()) {
                    listeners.forEach {
                        it.onAuthenticationStatusChanged(
                            AcquiredFaceAuthenticationStatus(acquireInfo)
                        )
                    }
                } else {
                    _authenticationStatus.value = AcquiredFaceAuthenticationStatus(acquireInfo)
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                val errorStatus = ErrorFaceAuthenticationStatus(errorCode, errString.toString())
                if (errorStatus.isLockoutError()) {
                    _isLockedOut.value = true
                }
                _isCurrentUserAuthenticated.value = false
                if (Flags.faceAuthAvoidDroppedStatuses()) {
                    listeners.forEach { it.onAuthenticationStatusChanged(errorStatus) }
                } else {
                    _authenticationStatus.value = errorStatus
                }
                if (errorStatus.isHardwareError()) {
                    faceAuthLogger.hardwareError(errorStatus)
                    handleFaceHardwareError()
                }
                faceAuthLogger.authenticationError(
                    errorCode,
                    errString,
                    errorStatus.isLockoutError(),
                    errorStatus.isCancellationError(),
                )
                onFaceAuthRequestCompleted()
            }

            override fun onAuthenticationHelp(code: Int, helpStr: CharSequence?) {
                if (Flags.faceAuthAvoidDroppedStatuses()) {
                    listeners.forEach {
                        it.onAuthenticationStatusChanged(
                            HelpFaceAuthenticationStatus(code, helpStr?.toString())
                        )
                    }
                } else {
                    _authenticationStatus.value =
                        HelpFaceAuthenticationStatus(code, helpStr?.toString())
                }
            }

            override fun onAuthenticationSucceeded(result: FaceManager.AuthenticationResult) {
                _isCurrentUserAuthenticated.value = result.userId == currentUserId
                if (Flags.faceAuthAvoidDroppedStatuses()) {
                    listeners.forEach {
                        it.onAuthenticationStatusChanged(SuccessFaceAuthenticationStatus(result))
                    }
                } else {
                    _authenticationStatus.value = SuccessFaceAuthenticationStatus(result)
                }
                faceAuthLogger.faceAuthSuccess(result)
                onFaceAuthRequestCompleted()
            }
        }

    private fun handleFaceHardwareError() {
        if (retryCount < HAL_ERROR_RETRY_MAX) {
            retryCount++
            halErrorRetryJob?.cancel()
            halErrorRetryJob =
                applicationScope.launch {
                    delay(HAL_ERROR_RETRY_TIMEOUT)
                    if (retryCount < HAL_ERROR_RETRY_MAX) {
                        faceAuthLogger.attemptingRetryAfterHardwareError(retryCount)
                        requestAuthenticate(
                            FaceAuthUiEvent.FACE_AUTH_TRIGGERED_RETRY_AFTER_HW_UNAVAILABLE,
                            fallbackToDetection = false,
                        )
                    }
                }
        }
    }

    private fun onFaceAuthRequestCompleted() {
        cancelNotReceivedHandlerJob?.cancel()
        _isAuthRunning.value = false
        authCancellationSignal = null
        // Updates to "cancellationInProgress" may re-trigger face auth
        // (see processPendingAuthRequests()), so we must update this after setting _isAuthRunning
        // to false.
        cancellationInProgress.value = false
    }

    private val detectionCallback =
        FaceManager.FaceDetectionCallback { sensorId, userId, isStrong ->
            _isDetectRunning.value = false
            faceAuthLogger.faceDetected()
            if (Flags.faceAuthAvoidDroppedStatuses()) {
                listeners.forEach {
                    it.onDetectionStatusChanged(FaceDetectionStatus(sensorId, userId, isStrong))
                }
            } else {
                _detectionStatus.value = FaceDetectionStatus(sensorId, userId, isStrong)
            }
        }

    override fun requestAuthenticate(uiEvent: FaceAuthUiEvent, fallbackToDetection: Boolean) {
        if (pendingAuthenticateRequest.value != null) {
            faceAuthLogger.ignoredFaceAuthTrigger(
                pendingAuthenticateRequest.value?.uiEvent,
                "Previously queued trigger skipped due to new request",
            )
        }
        faceAuthLogger.queueingRequest(uiEvent, fallbackToDetection)
        pendingAuthenticateRequest.value = AuthenticationRequest(uiEvent, fallbackToDetection)
    }

    private fun processPendingAuthRequests() {
        combine(
                pendingAuthenticateRequest,
                canRunFaceAuth,
                canRunDetection,
                cancellationInProgress,
            ) { pending, canRunAuth, canRunDetect, cancelInProgress ->
                if (
                    pending != null &&
                        !(canRunAuth || (canRunDetect && pending.fallbackToDetection)) ||
                        cancelInProgress
                ) {
                    faceAuthLogger.notProcessingRequestYet(
                        pending?.uiEvent,
                        canRunAuth,
                        canRunDetect,
                        cancelInProgress,
                    )
                    return@combine null
                } else {
                    return@combine pending
                }
            }
            .onEach {
                it?.let {
                    faceAuthLogger.processingRequest(it.uiEvent, it.fallbackToDetection)
                    clearPendingAuthRequest("Authenticate was invoked")
                    authenticate(it.uiEvent, it.fallbackToDetection)
                }
            }
            .flowOn(mainDispatcher)
            .launchIn(applicationScope)
    }

    private suspend fun authenticate(uiEvent: FaceAuthUiEvent, fallbackToDetection: Boolean) {
        if (_isAuthRunning.value) {
            faceAuthLogger.ignoredFaceAuthTrigger(uiEvent, "face auth is currently running")
            return
        }

        if (cancellationInProgress.value) {
            faceAuthLogger.ignoredFaceAuthTrigger(uiEvent, "cancellation in progress")
            return
        }

        if (canRunFaceAuth.value) {
            withContext(mainDispatcher) {
                // We always want to invoke face auth in the main thread.
                authCancellationSignal = CancellationSignal()
                _isAuthRunning.value = true
                uiEventsLogger.logWithInstanceIdAndPosition(
                    uiEvent,
                    0,
                    null,
                    keyguardSessionId,
                    uiEvent.extraInfo,
                )
                faceAuthLogger.authenticating(uiEvent)
                faceManager?.authenticate(
                    null,
                    authCancellationSignal,
                    faceAuthCallback,
                    null,
                    SysUiFaceAuthenticateOptions(
                            currentUserId,
                            uiEvent,
                            wakeReason = uiEvent.extraInfo,
                        )
                        .toFaceAuthenticateOptions(),
                )
            }
        } else if (canRunDetection.value) {
            if (fallbackToDetection) {
                faceAuthLogger.ignoredFaceAuthTrigger(
                    uiEvent,
                    "face auth gating check is false, falling back to detection.",
                )
                detect(uiEvent)
            } else {
                faceAuthLogger.ignoredFaceAuthTrigger(
                    uiEvent = uiEvent,
                    "face auth gating check is false and fallback to detection is not requested",
                )
            }
        } else {
            faceAuthLogger.ignoredFaceAuthTrigger(
                uiEvent,
                "face auth & detect gating check is false",
            )
        }
    }

    suspend fun detect(uiEvent: FaceAuthUiEvent) {
        if (!isDetectionSupported) {
            faceAuthLogger.detectionNotSupported(faceManager, faceManager?.sensorPropertiesInternal)
            return
        }
        if (_isAuthRunning.value) {
            faceAuthLogger.skippingDetection(_isAuthRunning.value, detectCancellationSignal != null)
            return
        }
        withContext(mainDispatcher) {
            _isDetectRunning.value = true
            // We always want to invoke face detect in the main thread.
            faceAuthLogger.faceDetectionStarted()
            traceSection("FaceAuthRepository#cancelDetection_detect") {
                detectCancellationSignal?.cancel()
            }
            detectCancellationSignal = CancellationSignal()
            detectCancellationSignal?.let {
                faceManager?.detectFace(
                    it,
                    detectionCallback,
                    SysUiFaceAuthenticateOptions(currentUserId, uiEvent, uiEvent.extraInfo)
                        .toFaceAuthenticateOptions(),
                )
            }
        }
    }

    private val currentUserId: Int
        get() = userRepository.getSelectedUserInfo().id

    private fun cancelDetection() {
        _isDetectRunning.value = false
        traceSection("FaceAuthRepository#cancelDetection") { detectCancellationSignal?.cancel() }
        detectCancellationSignal = null
    }

    override fun cancel() {
        if (authCancellationSignal == null && detectCancellationSignal == null) return

        traceSection("FaceAuthRepository#cancelAuth") { authCancellationSignal?.cancel() }
        cancelNotReceivedHandlerJob?.cancel()
        cancelNotReceivedHandlerJob =
            applicationScope.launch {
                delay(DEFAULT_CANCEL_SIGNAL_TIMEOUT)
                faceAuthLogger.cancelSignalNotReceived(
                    _isAuthRunning.value,
                    _isLockedOut.value,
                    cancellationInProgress.value,
                    pendingAuthenticateRequest.value?.uiEvent,
                )
                if (Flags.faceAuthAvoidDroppedStatuses()) {
                    listeners.forEach {
                        it.onAuthenticationStatusChanged(
                            ErrorFaceAuthenticationStatus.cancelNotReceivedError()
                        )
                    }
                } else {
                    _authenticationStatus.value =
                        ErrorFaceAuthenticationStatus.cancelNotReceivedError()
                }
                onFaceAuthRequestCompleted()
            }
        cancellationInProgress.value = true
        _isAuthRunning.value = false
        _isDetectRunning.value = false
    }

    override fun registerListener(
        listener: DeviceEntryFaceAuthRepository.FaceAuthRepositoryListener
    ) {
        listeners.add(listener)
    }

    override fun unregisterListener(
        listener: DeviceEntryFaceAuthRepository.FaceAuthRepositoryListener
    ) {
        listeners.remove(listener)
    }

    companion object {
        const val TAG = "DeviceEntryFaceAuthRepository"

        /**
         * If no cancel signal has been received after this amount of time, assume that it is
         * cancelled.
         */
        const val DEFAULT_CANCEL_SIGNAL_TIMEOUT = 3000L

        /** Number of allowed retries whenever there is a face hardware error */
        const val HAL_ERROR_RETRY_MAX = 5

        /** Timeout before retries whenever there is a HAL error. */
        const val HAL_ERROR_RETRY_TIMEOUT = 500L // ms
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("DeviceEntryFaceAuthRepositoryImpl state:")
        pw.println("  cancellationInProgress: $cancellationInProgress")
        pw.println("  _isLockedOut.value: ${_isLockedOut.value}")
        pw.println("  _isAuthRunning.value: ${_isAuthRunning.value}")
        pw.println("  isDetectionSupported: $isDetectionSupported")
        pw.println("  FaceManager state:")
        pw.println("    faceManager: $faceManager")
        pw.println("    sensorPropertiesInternal: ${faceManager?.sensorPropertiesInternal}")
        pw.println(
            "    supportsFaceDetection: " +
                "${faceManager?.sensorPropertiesInternal?.firstOrNull()?.supportsFaceDetection}"
        )
        pw.println("  _pendingAuthenticateRequest: ${pendingAuthenticateRequest.value}")
        pw.println("  authCancellationSignal: $authCancellationSignal")
        pw.println("  detectCancellationSignal: $detectCancellationSignal")
        if (!Flags.faceAuthAvoidDroppedStatuses()) {
            pw.println("  _authenticationStatus: ${_authenticationStatus.value}")
            pw.println("  _detectionStatus: ${_detectionStatus.value}")
        }
        pw.println("  currentUserId: $currentUserId")
        pw.println("  keyguardSessionId: $keyguardSessionId")
        pw.println("  lockscreenBypassEnabled: ${keyguardBypassController?.bypassEnabled ?: false}")
    }
}

/** "Not" the given flow. The return [Flow] will be true when [this] flow is false. */
private fun Flow<Boolean>.isFalse(): Flow<Boolean> {
    return this.map { !it }
}

private fun List<Pair<Flow<Boolean>, String>>.andAllFlows(
    combinedLoggingInfo: String,
    tableLogBuffer: TableLogBuffer,
): Flow<Boolean> {
    return combine(this.map { it.first }) {
        val combinedValue =
            it.reduceIndexed { index, accumulator, current ->
                tableLogBuffer.logChange(prefix = "", columnName = this[index].second, current)
                return@reduceIndexed accumulator && current
            }
        tableLogBuffer.logChange(prefix = "", combinedLoggingInfo, combinedValue)
        return@combine combinedValue
    }
}
