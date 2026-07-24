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

package com.android.systemui.deviceentry

import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.os.UserManager
import com.android.internal.annotations.GuardedBy
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.statusbar.policy.domain.interactor.DeviceProvisioningInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.InitializationChecker
import com.android.systemui.util.kotlin.pairwise
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Emits USER_PRESENT broadcast and notifies LockPatternUtils when the device is entered. */
@SysUISingleton
class DeviceEntryUserPresentStartable
@Inject
constructor(
    private val context: Context,
    @Background private val backgroundScope: CoroutineScope,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val lockPatternUtils: LockPatternUtils,
    private val userManager: UserManager,
    private val powerInteractor: PowerInteractor,
    private val deviceProvisioningInteractor: DeviceProvisioningInteractor,
    private val keyguardInteractor: KeyguardInteractor,
    private val initializationChecker: InitializationChecker,
) : CoreStartable {

    private val lock = Any()
    @GuardedBy("lock") private var bootCompleted = false
    @GuardedBy("lock") private var sendUserPresentOnBootCompleted = false

    override fun start() {
        if (!SceneContainerFlag.isEnabled) return

        backgroundScope.launch {
            deviceEntryInteractor.isDeviceEntered.collect { isEntered ->
                if (isEntered) {
                    sendUserPresentBroadcast()
                }
            }
        }

        if (Flags.userPresentBroadcast()) {
            backgroundScope.launch {
                powerInteractor.isAwake.collect { isAwake ->
                    if (isAwake) {
                        checkAndSendUserPresent()
                    }
                }
            }

            backgroundScope.launch {
                deviceProvisioningInteractor.isDeviceProvisioned.pairwise().collect {
                    (wasProvisioned, isDeviceProvisioned) ->
                    if (
                        !wasProvisioned &&
                            isDeviceProvisioned &&
                            keyguardInteractor.isSystemReady.value
                    ) {
                        sendUserPresentBroadcast()
                    }
                }
            }

            backgroundScope.launch {
                keyguardInteractor.isSystemReady.collect { checkAndSendUserPresent() }
            }
        }
    }

    override fun onBootCompleted() {
        synchronized(lock) {
            bootCompleted = true
            if (!sendUserPresentOnBootCompleted) {
                return
            }
        }
        backgroundScope.launch { sendUserPresentBroadcast() }
    }

    private fun shouldWaitForProvisioning(userId: Int): Boolean {
        return !deviceProvisioningInteractor.isDeviceProvisioned() &&
            !lockPatternUtils.isSecure(userId)
    }

    private fun checkAndSendUserPresent() {
        if (!keyguardInteractor.isSystemReady.value) {
            return
        }
        val userId = selectedUserInteractor.getSelectedUserId()
        if (lockPatternUtils.isLockScreenDisabled(userId)) {
            sendUserPresentBroadcast()
        } else if (shouldWaitForProvisioning(userId)) {
            lockPatternUtils.userPresent(userId)
        }
    }

    private fun sendUserPresentBroadcast() {
        synchronized(lock) {
            if (!bootCompleted) {
                sendUserPresentOnBootCompleted = true
                return
            }
        }

        val currentUserId = selectedUserInteractor.getSelectedUserId()
        if (initializationChecker.initializeComponents()) {
            // protected broadcast should only be sent for the main process
            for (profileId in userManager.getProfileIdsWithDisabled(currentUserId)) {
                context.sendBroadcastAsUser(
                    USER_PRESENT_INTENT,
                    UserHandle.of(profileId),
                    null,
                    USER_PRESENT_INTENT_OPTIONS,
                )
            }
        }
        lockPatternUtils.userPresent(currentUserId)
    }

    companion object {
        private val USER_PRESENT_INTENT =
            Intent(Intent.ACTION_USER_PRESENT)
                .addFlags(
                    Intent.FLAG_RECEIVER_REPLACE_PENDING or
                        Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT or
                        Intent.FLAG_RECEIVER_VISIBLE_TO_INSTANT_APPS
                )

        private val USER_PRESENT_INTENT_OPTIONS =
            BroadcastOptions.makeBasic()
                .setDeferralPolicy(BroadcastOptions.DEFERRAL_POLICY_UNTIL_ACTIVE)
                .setDeliveryGroupPolicy(BroadcastOptions.DELIVERY_GROUP_POLICY_MOST_RECENT)
                .toBundle()
    }
}
