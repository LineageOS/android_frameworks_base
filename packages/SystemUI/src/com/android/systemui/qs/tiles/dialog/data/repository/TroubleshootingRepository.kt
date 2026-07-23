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

package com.android.systemui.qs.tiles.dialog.data.repository

import android.annotation.WorkerThread
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.ResultReceiver
import android.provider.Settings.EXTRA_SUB_ID
import android.telephony.SubscriptionManager
import android.util.Log
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.EXTRA_KEY_ISSUE_SUBJECT
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.ISSUE_SUBJECT_IS_CELLULAR
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.ISSUE_SUBJECT_IS_WIFI
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_ACTION_OF_PREFERENCE_UI_FOOTER
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_CLASS_NAME
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_NAME_OF_PREFERENCE_UI_FOOTER
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_PACKAGE_NAME
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.RESULT_SUCCESS
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.qs.tiles.dialog.shared.model.EntryState
import com.android.systemui.qs.tiles.dialog.shared.model.NetworkTroubleshootingExtra
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingServiceConnection
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingState
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.pipeline.mobile.ui.MobileViewLogger.Companion.getIdForLogging
import com.android.systemui.user.data.repository.UserRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** An repository to communicate with the troubleshooting service. */
@SysUISingleton
class TroubleshootingRepository
@Inject
constructor(
    @param:ShadeDisplayAware val context: Context,
    @param:Background val bgHandler: Handler,
    private val userRepository: UserRepository,
    private val connectivityManager: ConnectivityManager,
    private val connectionFactory: TroubleshootingServiceConnection.Factory,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : ExclusiveActivatable() {
    private val connectionFlow = MutableStateFlow<TroubleshootingServiceConnection?>(null)

    private val _uiState: MutableStateFlow<TroubleshootingState> =
        MutableStateFlow(TroubleshootingState())

    /** A latest collection of [TroubleshootingState] to be observed. */
    val uiState: StateFlow<TroubleshootingState>
        get() = _uiState

    override suspend fun onActivated() {
        withContext(backgroundDispatcher) {
            if (hasDataSubscription()) {
                startListening()
            }
            try {
                needsTroubleshooting().collect { needsFix ->
                    if (needsFix) {
                        startListening()
                    } else if (!hasDataSubscription()) {
                        stopListening()
                    }
                }
            } finally {
                stopListening()
            }
        }
    }

    private fun needsTroubleshooting(): Flow<Boolean> =
        callbackFlow {
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            val cap = connectivityManager.getNetworkCapabilities(network)
                            if (cap?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                                trySend(true)
                            }
                        }

                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            if (
                                networkCapabilities.hasCapability(
                                    NetworkCapabilities.NET_CAPABILITY_VALIDATED
                                )
                            ) {
                                trySend(false)
                            }
                        }

                        override fun onLost(network: Network) {
                            val cap = connectivityManager.getNetworkCapabilities(network)
                            if (cap?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                                trySend(false)
                            }
                        }
                    }

                connectivityManager.registerDefaultNetworkCallback(callback)
                awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
            }
            .distinctUntilChanged()

    @WorkerThread
    private fun hasDataSubscription(): Boolean {
        return SubscriptionManager.getDefaultDataSubscriptionId() !=
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    /**
     * Starts listening for troubleshooting results. If already listening, this call does nothing.
     *
     * If this method is called multiple times while the service is connecting, the service will use
     * the most recently provided [ResultReceiver] to deliver callbacks.
     */
    fun startListening() {
        logD("startListening")
        if (connectionFlow.value != null) return
        val wifiReceiver =
            object : ResultReceiver(bgHandler) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    updateState(ISSUE_SUBJECT_IS_WIFI, resultCode)
                }
            }

        val mobileReceiver =
            object : ResultReceiver(bgHandler) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    updateState(ISSUE_SUBJECT_IS_CELLULAR, resultCode)
                }
            }

        val connection =
            connectionFactory.create(
                mapOf(
                    ISSUE_SUBJECT_IS_WIFI to wifiReceiver,
                    ISSUE_SUBJECT_IS_CELLULAR to mobileReceiver,
                )
            )
        val userHandle = userRepository.getSelectedUserInfo().userHandle
        if (connection.doesTroubleshootingServiceExists(context, userHandle)) {
            logD("Binding Troubleshooting Service... " + userHandle.getIdForLogging())
            connection.bindService(context, userHandle)
            connectionFlow.value = connection
        }
    }

    /** Stops listening and cleans up service connections. */
    fun stopListening() {
        logD("stopListening")
        connectionFlow.getAndUpdate { null }?.unbindService(context)
        _uiState.value = TroubleshootingState()
    }

    private fun updateState(subject: String, resultCode: Int) {
        val bundle = connectionFlow.value?.let { it.getDiagnosticUiInfos()[subject] }
        val title = bundle?.getString(KEY_NAME_OF_PREFERENCE_UI_FOOTER, "") ?: ""
        val isVisible = resultCode != RESULT_SUCCESS && title.isNotEmpty()
        val entry = EntryState.Data(isVisible = isVisible, title = title)

        _uiState.update { current ->
            val state = current ?: TroubleshootingState()
            when (subject) {
                ISSUE_SUBJECT_IS_WIFI -> state.copy(wifiState = entry)
                ISSUE_SUBJECT_IS_CELLULAR -> state.copy(mobileState = entry)
                else -> state
            }
        }
    }

    /** Gets the {@link Intent} to launch the troubleshooting page. */
    fun getTroubleshootingIntent(extra: NetworkTroubleshootingExtra): Intent? {
        val subjectKey =
            when (extra) {
                is NetworkTroubleshootingExtra.Wifi -> ISSUE_SUBJECT_IS_WIFI
                is NetworkTroubleshootingExtra.Cellular -> ISSUE_SUBJECT_IS_CELLULAR
            }

        val bundle = connectionFlow.value?.let { it.getDiagnosticUiInfos()[subjectKey] }

        val action = bundle?.getString(KEY_ACTION_OF_PREFERENCE_UI_FOOTER)
        if (action.isNullOrEmpty()) {
            logD("Invalid or missing troubleshooting data for $subjectKey")
            return null
        }

        val packageName = bundle.getString(KEY_PACKAGE_NAME, "")
        val className = bundle.getString(KEY_CLASS_NAME)

        val baseIntent =
            createBaseIntent(packageName, className, action)
                ?: run {
                    logW("Could not create base intent: missing package name for $subjectKey")
                    return null
                }

        return baseIntent.apply {
            putExtra(EXTRA_KEY_ISSUE_SUBJECT, subjectKey)
            when (extra) {
                is NetworkTroubleshootingExtra.Wifi -> {
                    putExtra(EXTRA_WIFI_SSID, extra.ssid)
                    putExtra(EXTRA_NETWORK_ID, extra.networkId)
                }
                is NetworkTroubleshootingExtra.Cellular -> {
                    putExtra(EXTRA_SUB_ID, extra.subId)
                }
            }
        }
    }

    /** Common logic to initialize an Intent with either a ComponentName or a Package target. */
    private fun createBaseIntent(packageName: String, className: String?, action: String): Intent? {
        if (packageName.isEmpty()) return null
        return Intent(action).apply {
            if (!className.isNullOrEmpty()) {
                component = ComponentName(packageName, className)
            } else {
                setPackage(packageName)
            }
        }
    }

    private fun logD(msg: String) = Log.d(TAG, msg)

    private fun logW(msg: String) = Log.w(TAG, msg)

    companion object {
        private const val TAG = "TroubleshootingRepository"
        private const val EXTRA_WIFI_SSID = "ssid"
        private const val EXTRA_NETWORK_ID = "network_id"
    }
}
