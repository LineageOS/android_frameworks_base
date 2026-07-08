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
 * limitations under the License
 */

package com.android.systemui.keyguard.data.repository

import android.app.admin.DevicePolicyManager
import android.app.admin.DevicePolicyManager.ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED
import android.content.Context
import android.content.IntentFilter
import android.hardware.biometrics.BiometricAuthenticator.TYPE_FACE
import android.hardware.biometrics.BiometricAuthenticator.TYPE_FINGERPRINT
import android.hardware.biometrics.BiometricAuthenticator.TYPE_NONE
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.IBiometricEnabledOnKeyguardCallback
import android.os.Looper
import android.os.UserHandle
import android.security.Flags.secureLockDevice
import android.util.Log
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.Dumpable
import com.android.systemui.biometrics.AuthController
import com.android.systemui.biometrics.data.repository.FacePropertyRepository
import com.android.systemui.biometrics.data.repository.FingerprintPropertyRepository
import com.android.systemui.biometrics.shared.model.SensorStrength
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dump.DumpManager
import com.android.systemui.keyguard.shared.model.AuthenticationFlags
import com.android.systemui.keyguard.shared.model.DevicePosture
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.pipeline.mobile.data.repository.MobileConnectionsRepository
import com.android.systemui.user.data.repository.UserRepository
import java.io.PrintWriter
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/**
 * Acts as source of truth for biometric authentication related settings like enrollments, device
 * policy specifically for device entry usage.
 *
 * Abstracts-away data sources and their schemas so the rest of the app doesn't need to worry about
 * upstream changes.
 */
interface BiometricSettingsRepository {
    /**
     * If the current user can enter the device using fingerprint. This is true if user has enrolled
     * fingerprints and fingerprint auth is not disabled for device entry through settings and
     * device policy
     */
    val isFingerprintEnrolledAndEnabled: StateFlow<Boolean>

    /**
     * If the current user can enter the device using fingerprint, right now.
     *
     * This returns true if there are no strong auth flags that restrict the user from using
     * fingerprint and [isFingerprintEnrolledAndEnabled] is true
     */
    val isFingerprintAuthCurrentlyAllowed: StateFlow<Boolean>

    /**
     * If the current user can use face auth to enter the device. This is true when the user has
     * face auth enrolled, and is enabled in settings/device policy.
     */
    val isFaceAuthEnrolledAndEnabled: StateFlow<Boolean>

    /**
     * If the current user can use face auth to enter the device right now. This is true when
     * [isFaceAuthEnrolledAndEnabled] is true and strong auth settings allow face auth to run and
     * face auth is supported by the current device posture.
     */
    val isFaceAuthCurrentlyAllowed: StateFlow<Boolean>

    /**
     * Whether face authentication is supported for the current device posture. Face auth can be
     * restricted to specific postures using [R.integer.config_face_auth_supported_posture]
     */
    val isFaceAuthSupportedInCurrentPosture: StateFlow<Boolean>

    /**
     * Whether the user manually locked down the device. This doesn't include device policy manager
     * lockdown.
     */
    val isCurrentUserInLockdown: Flow<Boolean>

    /**
     * Primary authentication on the bouncer is required as the first factor of Secure Lock Device
     * authentication, with both strong auth flags {@link
     * PRIMARY_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE} and {@link
     * STRONG_BIOMETRIC_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE} set and all biometrics disabled.
     *
     * False when FLAG_SECURE_LOCK_DEVICE is disabled.
     */
    val requiresPrimaryAuthForSecureLockDevice: Flow<Boolean>

    /**
     * Strong biometric-only authentication is requested following a successful primary
     * authentication on the bouncer, in order to complete the two-step authentication process for
     * device entry when secure lock device is enabled.
     *
     * During this step, only the {@link STRONG_BIOMETRIC_AUTH_REQUIRED_FOR_SECURE_LOCK_DEVICE}
     * strong auth flag is set, and primary authentication and non strong biometric authentication
     * are disabled.
     *
     * Becomes false upon successful device entry or exit from the biometric auth screen without
     * authentication (screen off, biometric lockout, etc).
     *
     * False when FLAG_SECURE_LOCK_DEVICE is disabled.
     */
    val requiresStrongBiometricAuthForSecureLockDevice: Flow<Boolean>

    /** Authentication flags set for the current user. */
    val authenticationFlags: StateFlow<AuthenticationFlags>

    /**
     * Whether non-strong biometrics are currently explicitly disallowed for the current user and
     * not just because all biometrics are disallowed.
     */
    val isNonStrongBiometricExplicitlyDisallowed: StateFlow<Boolean>
}

private const val TAG = "BiometricsRepositoryImpl"

@SysUISingleton
class BiometricSettingsRepositoryImpl
@Inject
constructor(
    @ShadeDisplayAware context: Context,
    lockPatternUtils: LockPatternUtils,
    broadcastDispatcher: BroadcastDispatcher,
    authController: AuthController,
    private val userRepository: UserRepository,
    devicePolicyManager: DevicePolicyManager,
    @Application scope: CoroutineScope,
    @Background backgroundDispatcher: CoroutineDispatcher,
    @Background backgroundLooper: Looper,
    biometricManager: BiometricManager?,
    devicePostureRepository: DevicePostureRepository,
    facePropertyRepository: FacePropertyRepository,
    fingerprintPropertyRepository: FingerprintPropertyRepository,
    mobileConnectionsRepository: MobileConnectionsRepository,
    dumpManager: DumpManager,
) : BiometricSettingsRepository, Dumpable {

    private val biometricsEnabledForUser = mutableMapOf<Int, Boolean>()
    private val fingerprintEnabledForUser = mutableMapOf<Int, Boolean>()
    private val faceEnabledForUser = mutableMapOf<Int, Boolean>()

    override val isFaceAuthSupportedInCurrentPosture: StateFlow<Boolean>

    private val strongAuthTracker =
        StrongAuthTracker(userRepository, context, backgroundLooper, scope)

    override val authenticationFlags: StateFlow<AuthenticationFlags> =
        strongAuthTracker.currentUserAuthFlags

    override val isCurrentUserInLockdown: Flow<Boolean> =
        authenticationFlags.map { it.isInUserLockdown }

    override val requiresPrimaryAuthForSecureLockDevice: Flow<Boolean> =
        if (secureLockDevice()) {
            authenticationFlags.map { it.isPrimaryAuthRequiredForSecureLockDevice }
        } else {
            flowOf(false)
        }

    override val requiresStrongBiometricAuthForSecureLockDevice: Flow<Boolean> =
        if (secureLockDevice()) {
            authenticationFlags.map {
                !it.isPrimaryAuthRequiredForSecureLockDevice &&
                    it.isStrongBiometricAuthRequiredForSecureLockDevice &&
                    !it.isPrimaryAuthRequiredAfterLockout
            }
        } else {
            flowOf(false)
        }

    init {
        Log.d(TAG, "Registering StrongAuthTracker")
        lockPatternUtils.registerStrongAuthTracker(strongAuthTracker)
        dumpManager.registerDumpable(this)
        val configFaceAuthSupportedPosture =
            DevicePosture.toPosture(
                context.resources.getInteger(R.integer.config_face_auth_supported_posture)
            )
        isFaceAuthSupportedInCurrentPosture =
            if (configFaceAuthSupportedPosture == DevicePosture.UNKNOWN) {
                    flowOf(true)
                } else {
                    devicePostureRepository.currentDevicePosture.map {
                        it == configFaceAuthSupportedPosture
                    }
                }
                .onEach { Log.d(TAG, "isFaceAuthSupportedInCurrentPosture value changed to: $it") }
                .stateIn(
                    scope,
                    SharingStarted.WhileSubscribed(),
                    (configFaceAuthSupportedPosture == DevicePosture.UNKNOWN) ||
                        (devicePostureRepository.getCurrentDevicePosture() ==
                            configFaceAuthSupportedPosture),
                )
    }

    override fun dump(pw: PrintWriter, args: Array<String?>) {
        pw.println("isFingerprintEnrolledAndEnabled=${isFingerprintEnrolledAndEnabled.value}")
        pw.println("isFingerprintAuthCurrentlyAllowed=${isFingerprintAuthCurrentlyAllowed.value}")
        pw.println("isNonStrongBiometricAllowed=${isNonStrongBiometricAllowed.value}")
        pw.println("isStrongBiometricAllowed=${isStrongBiometricAllowed.value}")
    }

    /** UserId of the current selected user. */
    private val selectedUserId: Flow<Int> =
        userRepository.selectedUserInfo.map { it.id }.distinctUntilChanged()

    private val devicePolicyChangedForAllUsers =
        broadcastDispatcher.broadcastFlow(
            filter = IntentFilter(ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED),
            user = UserHandle.ALL,
        )

    private val isFingerprintEnrolled: Flow<Boolean> =
        selectedUserId.flatMapLatest { currentUserId ->
            callbackFlow {
                val callback =
                    object : AuthController.Callback {
                        override fun onEnrollmentsChanged(
                            sensorBiometricType: BiometricType,
                            userId: Int,
                            hasEnrollments: Boolean,
                        ) {
                            if (sensorBiometricType.isFingerprint && userId == currentUserId) {
                                trySendWithFailureLogging(
                                    hasEnrollments,
                                    TAG,
                                    "update fpEnrollment",
                                )
                            }
                        }
                    }
                authController.addCallback(callback)
                trySendWithFailureLogging(
                    authController.isFingerprintEnrolled(currentUserId),
                    TAG,
                    "Initial value of fingerprint enrollment",
                )
                awaitClose { authController.removeCallback(callback) }
            }
        }

    private val isFaceEnrolled: Flow<Boolean> =
        selectedUserId.flatMapLatest { selectedUserId: Int ->
            callbackFlow {
                val callback =
                    object : AuthController.Callback {
                        override fun onEnrollmentsChanged(
                            sensorBiometricType: BiometricType,
                            userId: Int,
                            hasEnrollments: Boolean,
                        ) {
                            if (sensorBiometricType == BiometricType.FACE) {
                                trySendWithFailureLogging(
                                    authController.isFaceAuthEnrolled(selectedUserId),
                                    TAG,
                                    "Face enrollment changed",
                                )
                            }
                        }
                    }
                authController.addCallback(callback)
                trySendWithFailureLogging(
                    authController.isFaceAuthEnrolled(selectedUserId),
                    TAG,
                    "Initial value of face auth enrollment",
                )
                awaitClose { authController.removeCallback(callback) }
            }
        }

    private val isFingerprintEnabledForCurrentUser: Flow<Boolean> =
        userRepository.selectedUserInfo.flatMapLatest { userInfo ->
            areBiometricsEnabledForDeviceEntryFromUserSetting.map {
                if (com.android.settings.flags.Flags.biometricsOnboardingEducation()) {
                    fingerprintEnabledForUser[userInfo.id] ?: false
                } else {
                    biometricsEnabledForUser[userInfo.id] ?: false
                }
            }
        }

    private val isFaceEnabledForCurrentUser: Flow<Boolean> =
        userRepository.selectedUserInfo.flatMapLatest { userInfo ->
            areBiometricsEnabledForDeviceEntryFromUserSetting.map {
                if (com.android.settings.flags.Flags.biometricsOnboardingEducation()) {
                    faceEnabledForUser[userInfo.id] ?: false
                } else {
                    biometricsEnabledForUser[userInfo.id] ?: false
                }
            }
        }

    private val isFaceEnabledByDevicePolicy: Flow<Boolean> =
        combine(selectedUserId, devicePolicyChangedForAllUsers) { userId, _ ->
                devicePolicyManager.isFaceDisabled(userId)
            }
            .onStart {
                emit(devicePolicyManager.isFaceDisabled(userRepository.getSelectedUserInfo().id))
            }
            .flowOn(backgroundDispatcher)
            .distinctUntilChanged()

    private val isFaceAuthenticationEnabled: Flow<Boolean> =
        combine(isFaceEnabledForCurrentUser, isFaceEnabledByDevicePolicy) {
            biometricsManagerSetting,
            devicePolicySetting ->
            biometricsManagerSetting && devicePolicySetting
        }

    private val areBiometricsEnabledForDeviceEntryFromUserSetting: Flow<Triple<Int, Boolean, Int>> =
        callbackFlow {
                val callback =
                    object : IBiometricEnabledOnKeyguardCallback.Stub() {
                        override fun onChanged(enabled: Boolean, userId: Int, modality: Int) {
                            trySendWithFailureLogging(
                                Triple(userId, enabled, modality),
                                TAG,
                                "biometricsEnabled state changed",
                            )
                        }
                    }
                biometricManager?.registerEnabledOnKeyguardCallback(callback)
                awaitClose {}
            }
            .onEach {
                if (com.android.settings.flags.Flags.biometricsOnboardingEducation()) {
                    when (it.third) {
                        TYPE_FACE -> {
                            faceEnabledForUser[it.first] = it.second
                        }
                        TYPE_FINGERPRINT -> {
                            fingerprintEnabledForUser[it.first] = it.second
                        }
                    }
                } else {
                    biometricsEnabledForUser[it.first] = it.second
                }
            }
            // This is because the callback is binder-based and we want to avoid multiple callbacks
            // being registered.
            .stateIn(scope, SharingStarted.Eagerly, Triple(0, false, TYPE_NONE))

    private val isStrongBiometricAllowed: StateFlow<Boolean> =
        strongAuthTracker.isStrongBiometricAllowed.stateIn(
            scope,
            SharingStarted.Eagerly,
            strongAuthTracker.isBiometricAllowedForUser(
                true,
                userRepository.getSelectedUserInfo().id,
            ),
        )

    private val isNonStrongBiometricAllowed: StateFlow<Boolean> =
        strongAuthTracker.isNonStrongBiometricAllowed.stateIn(
            scope,
            SharingStarted.Eagerly,
            strongAuthTracker.isBiometricAllowedForUser(
                false,
                userRepository.getSelectedUserInfo().id,
            ),
        )

    override val isNonStrongBiometricExplicitlyDisallowed: StateFlow<Boolean> =
        strongAuthTracker.isNonStrongBiometricExplicitlyDisallowed

    private val isFingerprintBiometricAllowed: Flow<Boolean> =
        fingerprintPropertyRepository.strength.flatMapLatest {
            if (it == SensorStrength.STRONG) isStrongBiometricAllowed
            else isNonStrongBiometricAllowed
        }

    private val isFaceBiometricsAllowed: StateFlow<Boolean> =
        facePropertyRepository.sensorInfo
            .flatMapLatest {
                if (it?.strength == SensorStrength.STRONG) isStrongBiometricAllowed
                else isNonStrongBiometricAllowed
            }
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                facePropertyRepository.sensorInfo.value.let {
                    if (it?.strength == SensorStrength.STRONG) isStrongBiometricAllowed.value
                    else isNonStrongBiometricAllowed.value
                },
            )

    private val isFingerprintEnabledByDevicePolicy: Flow<Boolean> =
        selectedUserId.flatMapLatest { userId ->
            devicePolicyChangedForAllUsers
                .transformLatest { emit(devicePolicyManager.isFingerprintDisabled(userId)) }
                .onStart { emit(devicePolicyManager.isFingerprintDisabled(userId)) }
                .flowOn(backgroundDispatcher)
                .distinctUntilChanged()
        }

    override val isFingerprintEnrolledAndEnabled: StateFlow<Boolean> =
        combine(
                isFingerprintEnrolled,
                isFingerprintEnabledForCurrentUser,
                isFingerprintEnabledByDevicePolicy,
            ) { enrolled, enabledForCurrentUser, devicePolicyEnabled ->
                enrolled && enabledForCurrentUser && devicePolicyEnabled
            }
            .stateIn(scope, SharingStarted.Eagerly, false)

    override val isFingerprintAuthCurrentlyAllowed: StateFlow<Boolean> =
        combine(isFingerprintEnrolledAndEnabled, isFingerprintBiometricAllowed) {
                enrolledAndEnabled,
                allowed ->
                enrolledAndEnabled && allowed
            }
            .stateIn(scope, SharingStarted.Eagerly, false)

    override val isFaceAuthEnrolledAndEnabled: StateFlow<Boolean> =
        combine(
                isFaceAuthenticationEnabled,
                isFaceEnrolled,
                mobileConnectionsRepository.isAnySimSecure,
            ) { enabled, enrolled, isAnySimSecure ->
                enabled && enrolled && !isAnySimSecure
            }
            .stateIn(scope, SharingStarted.Eagerly, false)

    override val isFaceAuthCurrentlyAllowed: StateFlow<Boolean> =
        combine(
                isFaceAuthEnrolledAndEnabled,
                isFaceBiometricsAllowed,
                isFaceAuthSupportedInCurrentPosture,
            ) { enrolledAndEnabled, allowed, supportedInCurrentPosture ->
                enrolledAndEnabled && allowed && supportedInCurrentPosture
            }
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                isFaceAuthEnrolledAndEnabled.value &&
                    isFaceBiometricsAllowed.value &&
                    isFaceAuthSupportedInCurrentPosture.value,
            )
}

private class StrongAuthTracker(
    private val userRepository: UserRepository,
    @ShadeDisplayAware context: Context?,
    @Background backgroundLooper: Looper,
    scope: CoroutineScope,
) : LockPatternUtils.StrongAuthTracker(context, backgroundLooper) {

    private val selectedUserId =
        userRepository.selectedUserInfo.map { it.id }.distinctUntilChanged()

    // Backing field for onStrongAuthRequiredChanged
    private val _authFlags =
        MutableStateFlow(AuthenticationFlags(currentUserId, getStrongAuthForUser(currentUserId)))

    // Backing field for onIsNonStrongBiometricAllowedChanged
    private val _nonStrongBiometricAllowed =
        MutableStateFlow(
            Pair(currentUserId, isNonStrongBiometricAllowedAfterIdleTimeout(currentUserId))
        )

    val currentUserAuthFlags: StateFlow<AuthenticationFlags> =
        selectedUserId
            .flatMapLatest { userId ->
                _authFlags
                    .map { AuthenticationFlags(userId, getStrongAuthForUser(userId)) }
                    .onEach { Log.d(TAG, "currentUser authFlags changed, new value: $it") }
                    .onStart { emit(AuthenticationFlags(userId, getStrongAuthForUser(userId))) }
            }
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                AuthenticationFlags(currentUserId, getStrongAuthForUser(currentUserId)),
            )

    /** isStrongBiometricAllowed for the current user. */
    val isStrongBiometricAllowed: Flow<Boolean> =
        currentUserAuthFlags.map { isBiometricAllowedForUser(true, it.userId) }

    /** isNonStrongBiometricExplicitlyDisallowed for the current user. */
    val isNonStrongBiometricExplicitlyDisallowed: StateFlow<Boolean> =
        selectedUserId
            .flatMapLatest { userId ->
                _nonStrongBiometricAllowed
                    .filter { it.first == userId }
                    .map { !it.second }
                    .onStart { emit(!isNonStrongBiometricAllowedAfterIdleTimeout(userId)) }
                    .distinctUntilChanged()
                    .onEach {
                        Log.d(
                            TAG,
                            "isNonStrongBiometricExplicitlyDisallowed changed for current user: $it",
                        )
                    }
            }
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                !isNonStrongBiometricAllowedAfterIdleTimeout(
                    userRepository.getSelectedUserInfo().id
                ),
            )

    /** isNonStrongBiometricAllowed for the current user. */
    val isNonStrongBiometricAllowed: Flow<Boolean> =
        combine(isNonStrongBiometricExplicitlyDisallowed, isStrongBiometricAllowed) {
            nonStrongBiometricExplicitlyDisallowed,
            strongBiometricAllowed ->
            !nonStrongBiometricExplicitlyDisallowed && strongBiometricAllowed
        }

    private val currentUserId
        get() = userRepository.getSelectedUserInfo().id

    override fun onStrongAuthRequiredChanged(userId: Int) {
        val newFlags = getStrongAuthForUser(userId)
        _authFlags.value = AuthenticationFlags(userId, newFlags)
        Log.d(TAG, "onStrongAuthRequiredChanged for userId: $userId, flag value: $newFlags")
    }

    override fun onIsNonStrongBiometricAllowedChanged(userId: Int) {
        val allowed = isNonStrongBiometricAllowedAfterIdleTimeout(userId)
        _nonStrongBiometricAllowed.value = Pair(userId, allowed)
        Log.d(TAG, "onIsNonStrongBiometricAllowedChanged for userId: $userId, $allowed")
    }
}

private fun DevicePolicyManager.isFaceDisabled(userId: Int): Boolean =
    isNotActive(userId, DevicePolicyManager.KEYGUARD_DISABLE_FACE)

private fun DevicePolicyManager.isFingerprintDisabled(userId: Int): Boolean =
    isNotActive(userId, DevicePolicyManager.KEYGUARD_DISABLE_FINGERPRINT)

private fun DevicePolicyManager.isNotActive(userId: Int, policy: Int): Boolean =
    (getKeyguardDisabledFeatures(null, userId) and policy) == 0
