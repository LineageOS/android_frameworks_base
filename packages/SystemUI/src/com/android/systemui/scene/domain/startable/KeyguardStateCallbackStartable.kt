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

package com.android.systemui.scene.domain.startable

import android.annotation.WorkerThread
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import androidx.annotation.BinderThread
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.internal.policy.IKeyguardStateCallback
import com.android.systemui.CoreStartable
import com.android.systemui.bouncer.domain.interactor.SimBouncerInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.keyguard.domain.interactor.TrustInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Keeps all [IKeyguardStateCallback]s hydrated with the latest state. */
@SysUISingleton
class KeyguardStateCallbackStartable
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val simBouncerInteractor: SimBouncerInteractor,
    private val trustInteractor: TrustInteractor,
) : CoreStartable {

    private val callbacks = RemoteCallbackList<IKeyguardStateCallback>()

    override fun start() {
        if (!SceneContainerFlag.isEnabled) {
            return
        }

        hydrateKeyguardShowingAndInputRestrictionStates()
        hydrateSimSecureState()
        notifyWhenTrustChanged()
    }

    @BinderThread
    fun addCallback(callback: IKeyguardStateCallback) {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            return
        }

        safelyInvokeCallback(callback) {
            sendSnapshot(
                KeyguardStateSnapshot(
                    isShowing = !deviceEntryInteractor.isDeviceEntered.value,
                    userId = selectedUserInteractor.getSelectedUserId(),
                    isTrusted = trustInteractor.isTrusted.value,
                    isSimSecure = simBouncerInteractor.isAnySimSecure.value,
                )
            )
        }

        callbacks.register(callback)
    }

    private fun hydrateKeyguardShowingAndInputRestrictionStates() {
        applicationScope.launch(context = backgroundDispatcher) {
            combine(
                    selectedUserInteractor.selectedUser,
                    deviceEntryInteractor.isDeviceEntered,
                    ::Pair,
                )
                .distinctUntilChanged()
                .collectLatest { (selectedUserId, isDeviceEntered) ->
                    broadcastToCallbacks {
                        val isShowing = !isDeviceEntered
                        onShowingStateChanged(isShowing, selectedUserId)
                        // TODO(b/348644111): add support for mNeedToReshowWhenReenabled.
                        onInputRestrictedStateChanged(isShowing)
                    }
                }
        }
    }

    private fun hydrateSimSecureState() {
        applicationScope.launch(context = backgroundDispatcher) {
            simBouncerInteractor.isAnySimSecure.collect { isSimSecured ->
                broadcastToCallbacks { onSimSecureStateChanged(isSimSecured) }
            }
        }
    }

    private fun notifyWhenTrustChanged() {
        applicationScope.launch(context = backgroundDispatcher) {
            trustInteractor.isTrusted.collect { isTrusted ->
                broadcastToCallbacks { onTrustedChanged(isTrusted) }
            }
        }
    }

    @WorkerThread
    private fun broadcastToCallbacks(action: IKeyguardStateCallback.() -> Unit) {
        val count = callbacks.beginBroadcast()
        try {
            repeat(count) { index ->
                safelyInvokeCallback(callbacks.getBroadcastItem(index), action)
            }
        } finally {
            callbacks.finishBroadcast()
        }
    }

    private inline fun safelyInvokeCallback(
        callback: IKeyguardStateCallback,
        action: IKeyguardStateCallback.() -> Unit,
    ) {
        try {
            callback.action()
        } catch (e: RemoteException) {
            Log.e(TAG, "RemoteException invoking KeyguardStateCallback", e)
        }
    }

    private fun IKeyguardStateCallback.sendSnapshot(snapshot: KeyguardStateSnapshot) {
        onShowingStateChanged(snapshot.isShowing, snapshot.userId)
        onInputRestrictedStateChanged(snapshot.isShowing)
        onTrustedChanged(snapshot.isTrusted)
        onSimSecureStateChanged(snapshot.isSimSecure)
    }

    internal data class KeyguardStateSnapshot(
        val isShowing: Boolean,
        val userId: Int,
        val isTrusted: Boolean,
        val isSimSecure: Boolean,
    )

    companion object {
        private const val TAG = "KeyguardStateCallbackStartable"
    }
}
