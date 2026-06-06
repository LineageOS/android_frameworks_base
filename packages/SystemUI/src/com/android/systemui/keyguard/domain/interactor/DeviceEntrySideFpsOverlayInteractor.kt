/*
 *   Copyright (C) 2023 The Android Open Source Project
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package com.android.systemui.keyguard.domain.interactor

import android.content.Context
import android.security.Flags.secureLockDevice
import android.util.Log
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor
import com.android.systemui.bouncer.domain.interactor.PrimaryBouncerInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.data.repository.DeviceEntryFingerprintAuthRepository
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.securelockdevice.domain.interactor.SecureLockDeviceInteractor
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach

/**
 * Encapsulates business logic for device entry events that impact the side fingerprint sensor
 * overlay.
 */
@SysUISingleton
class DeviceEntrySideFpsOverlayInteractor
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    deviceEntryFingerprintAuthRepository: DeviceEntryFingerprintAuthRepository,
    private val sceneInteractor: LegacySceneInteractor,
    private val primaryBouncerInteractor: PrimaryBouncerInteractor,
    secureLockDeviceInteractor: SecureLockDeviceInteractor,
    alternateBouncerInteractor: AlternateBouncerInteractor,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
) {

    private val isSideFpsIndicatorOnPrimaryBouncerEnabled: Boolean
        get() = context.resources.getBoolean(R.bool.config_show_sidefps_hint_on_bouncer)

    private val isBouncerOverlayActive: Flow<Boolean> =
        if (SceneContainerFlag.isEnabled) {
            sceneInteractor.currentOverlays.map { Overlays.Bouncer in it }.distinctUntilChanged()
        } else {
            flowOf(false)
        }

    private val isBiometricAuthRequestedForSecureLockDevice: Flow<Boolean> =
        if (secureLockDevice()) {
            secureLockDeviceInteractor.requiresStrongBiometricAuthForSecureLockDevice
        } else {
            flowOf(false)
        }

    /**
     * Indicates when secure lock device is requesting SFPS auth and the SFPS indicator should be
     * shown on the UI
     */
    val showIndicatorForSecureLockDeviceBiometricAuth: Flow<Boolean> =
        if (secureLockDevice()) {
            isBiometricAuthRequestedForSecureLockDevice
                .map { biometricAuthRequested ->
                    biometricAuthRequested &&
                        keyguardUpdateMonitor.isFingerprintDetectionRunning &&
                        keyguardUpdateMonitor.isUnlockingWithFingerprintAllowed
                }
                .distinctUntilChanged()
                .onEach { Log.d(TAG, "showIndicatorForSecureLockDeviceBiometricAuth updated: $it") }
        } else {
            flowOf(false)
        }

    private val showIndicatorForPrimaryBouncer: Flow<Boolean> =
        merge(
                // Legacy bouncer visibility changes.
                primaryBouncerInteractor.isShowing,
                primaryBouncerInteractor.startingToHide,
                primaryBouncerInteractor.startingDisappearAnimation.filterNotNull(),
                // Bouncer scene visibility changes.
                isBouncerOverlayActive,
                deviceEntryFingerprintAuthRepository.shouldUpdateIndicatorVisibility.filter { it },
            )
            .map {
                isBouncerActive() &&
                    isSideFpsIndicatorOnPrimaryBouncerEnabled &&
                    keyguardUpdateMonitor.isFingerprintDetectionRunning &&
                    keyguardUpdateMonitor.isUnlockingWithFingerprintAllowed
            }
            .onEach { Log.d(TAG, "showIndicatorForPrimaryBouncer updated: $it") }

    private val showIndicatorForAlternateBouncer: Flow<Boolean> =
        // Note: this interactor internally verifies that SideFPS is enabled and running.
        alternateBouncerInteractor.isVisible.onEach {
            Log.d(TAG, "showIndicatorForAlternateBouncer updated: $it")
        }

    /**
     * Indicates whether the primary or alternate bouncers request showing the side fingerprint
     * sensor indicator.
     */
    val showIndicatorForDeviceEntry: Flow<Boolean> =
        combine(
                showIndicatorForPrimaryBouncer,
                showIndicatorForAlternateBouncer,
                showIndicatorForSecureLockDeviceBiometricAuth,
            ) {
                showForPrimaryBouncer,
                showForAlternateBouncer,
                showIndicatorForSecureLockDeviceBiometricAuth ->
                showForPrimaryBouncer ||
                    showForAlternateBouncer ||
                    showIndicatorForSecureLockDeviceBiometricAuth
            }
            .distinctUntilChanged()
            .onEach { Log.d(TAG, "showIndicatorForDeviceEntry updated: $it") }

    private fun isBouncerActive(): Boolean {
        if (SceneContainerFlag.isEnabled) {
            return Overlays.Bouncer in sceneInteractor.currentOverlays.value
        }
        return primaryBouncerInteractor.isBouncerShowing() &&
            !primaryBouncerInteractor.isAnimatingAway()
    }

    companion object {
        private const val TAG = "DeviceEntrySideFpsOverlayInteractor"
    }
}
