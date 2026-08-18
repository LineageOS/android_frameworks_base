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
import com.android.systemui.Flags.keyguardStateCallbackStartableRefactor
import com.android.systemui.bouncer.domain.interactor.SimBouncerInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.keyguard.DismissCallbackRegistry
import com.android.systemui.keyguard.domain.interactor.TrustInteractor
import com.android.systemui.keyguard.domain.interactor.WindowManagerLockscreenVisibilityInteractor
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.kotlin.pairwiseBy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

/** Keeps all [IKeyguardStateCallback]s hydrated with the latest state. */
@SysUISingleton
class KeyguardStateCallbackStartable
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Main private val mainDispatcher: CoroutineDispatcher,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val simBouncerInteractor: SimBouncerInteractor,
    private val trustInteractor: TrustInteractor,
    private val dismissCallbackRegistry: DismissCallbackRegistry,
    private val wmLockscreenVisibilityInteractor: WindowManagerLockscreenVisibilityInteractor,
    private val logger: KeyguardStateCallbackLogger,
) : CoreStartable {

    private val callbacks = RemoteCallbackList<IKeyguardStateCallback>()
    private val channel = Channel<CallbackAction>(Channel.BUFFERED)

    override fun start() {
        if (!SceneContainerFlag.isEnabled) {
            return
        }

        hydrateCallbacks()
    }

    @BinderThread
    fun addCallback(callback: IKeyguardStateCallback) {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            return
        }

        val isShowing =
            if (keyguardStateCallbackStartableRefactor()) {
                wmLockscreenVisibilityInteractor.lockscreenVisibility.value.first
            } else {
                !deviceEntryInteractor.isDeviceEntered.value
            }
        val userId = selectedUserInteractor.getSelectedUserId()
        val isTrusted = trustInteractor.isTrusted.value
        val isSimSecure = simBouncerInteractor.isAnySimSecure.value

        sendInitialState(callback, isShowing, userId, isTrusted, isSimSecure)
        callbacks.register(callback)

        logger.logCallbackAdded(
            isShowing = isShowing,
            userId = userId,
            isInputRestricted = isShowing,
            isTrusted = isTrusted,
            isSimSecure = isSimSecure,
            totalRegistered = callbacks.registeredCallbackCount,
        )
    }

    private fun hydrateCallbacks() {
        applicationScope.launch(context = backgroundDispatcher) {
            launch { collectShowingChanges() }
            launch { collectSimSecureChanges() }
            launch { collectTrustChanges() }
            launch { channel.receiveAsFlow().collect { broadcastToCallbacks(it) } }
        }
    }

    private suspend fun collectShowingChanges() {
        val showingFlow =
            if (keyguardStateCallbackStartableRefactor()) {
                combine(
                    selectedUserInteractor.selectedUser,
                    wmLockscreenVisibilityInteractor.lockscreenVisibility.map { it.first },
                    ::Pair,
                )
            } else {
                combine(
                    selectedUserInteractor.selectedUser,
                    deviceEntryInteractor.isDeviceEntered.map { !it },
                    ::Pair,
                )
            }

        showingFlow
            .distinctUntilChanged()
            .pairwiseBy(initialValue = null) { previous, current ->
                val (selectedUserId, isShowing) = current
                val wasShowing = previous?.second
                val isUnlock = wasShowing == true && !isShowing
                CallbackAction.ShowingChanged(
                    isShowing = isShowing,
                    userId = selectedUserId,
                    isUnlock = isUnlock,
                )
            }
            .collect { action -> channel.send(action) }
    }

    private suspend fun collectSimSecureChanges() {
        simBouncerInteractor.isAnySimSecure.collect { isSimSecured ->
            channel.send(CallbackAction.SimSecureChanged(isSimSecured))
        }
    }

    private suspend fun collectTrustChanges() {
        trustInteractor.isTrusted.collect { isTrusted ->
            channel.send(CallbackAction.TrustChanged(isTrusted))
        }
    }

    @WorkerThread
    private suspend fun broadcastToCallbacks(action: CallbackAction) {
        val count = callbacks.beginBroadcast()
        logger.logBroadcastDispatch(action, count)
        try {
            repeat(count) { index ->
                val item = callbacks.getBroadcastItem(index)
                try {
                    action.execute(item)
                } catch (e: RemoteException) {
                    Log.e(TAG, "RemoteException invoking KeyguardStateCallback for $action", e)
                }
            }
        } finally {
            callbacks.finishBroadcast()
        }

        if (
            keyguardStateCallbackStartableRefactor() &&
                action is CallbackAction.ShowingChanged &&
                action.isUnlock
        ) {
            try {
                withContext(mainDispatcher) { dismissCallbackRegistry.notifyDismissSucceeded() }
            } catch (e: Throwable) {
                Log.e(TAG, "Exception dispatching notifyDismissSucceeded", e)
            }
        }
    }

    private fun sendInitialState(
        callback: IKeyguardStateCallback,
        isShowing: Boolean,
        userId: Int,
        isTrusted: Boolean,
        isSimSecure: Boolean,
    ) {
        try {
            callback.onShowingStateChanged(isShowing, userId)
            // TODO(b/348644111): add support for mNeedToReshowWhenReenabled.
            callback.onInputRestrictedStateChanged(isShowing)
            callback.onTrustedChanged(isTrusted)
            callback.onSimSecureStateChanged(isSimSecure)
        } catch (e: RemoteException) {
            Log.e(TAG, "RemoteException invoking initial KeyguardStateCallback", e)
        }
    }

    sealed interface CallbackAction {
        /** Executes the right action on the callback, following the command pattern. */
        fun execute(callback: IKeyguardStateCallback)

        fun logDispatch(logBuffer: LogBuffer, clientCount: Int)

        data class ShowingChanged(
            val isShowing: Boolean,
            val userId: Int,
            val isUnlock: Boolean = false,
        ) : CallbackAction {
            override fun execute(callback: IKeyguardStateCallback) {
                callback.onShowingStateChanged(isShowing, userId)
                // TODO(b/348644111): add support for mNeedToReshowWhenReenabled.
                callback.onInputRestrictedStateChanged(isShowing)
            }

            override fun logDispatch(logBuffer: LogBuffer, clientCount: Int) {
                logBuffer.log(
                    TAG,
                    LogLevel.INFO,
                    {
                        bool1 = isShowing
                        int1 = userId
                        int2 = clientCount
                    },
                    {
                        "Broadcasting ShowingChanged [showing=$bool1, user=$int1] to $int2 client(s)"
                    },
                )
            }
        }

        data class SimSecureChanged(val isSimSecure: Boolean) : CallbackAction {
            override fun execute(callback: IKeyguardStateCallback) {
                callback.onSimSecureStateChanged(isSimSecure)
            }

            override fun logDispatch(logBuffer: LogBuffer, clientCount: Int) {
                logBuffer.log(
                    TAG,
                    LogLevel.INFO,
                    {
                        bool1 = isSimSecure
                        int1 = clientCount
                    },
                    { "Broadcasting SimSecureChanged [simSecure=$bool1] to $int1 client(s)" },
                )
            }
        }

        data class TrustChanged(val isTrusted: Boolean) : CallbackAction {
            override fun execute(callback: IKeyguardStateCallback) {
                callback.onTrustedChanged(isTrusted)
            }

            override fun logDispatch(logBuffer: LogBuffer, clientCount: Int) {
                logBuffer.log(
                    TAG,
                    LogLevel.INFO,
                    {
                        bool1 = isTrusted
                        int1 = clientCount
                    },
                    { "Broadcasting TrustChanged [trusted=$bool1] to $int1 client(s)" },
                )
            }
        }
    }

    companion object {
        internal const val TAG = "KeyguardStateCallbackStartable"
    }
}
