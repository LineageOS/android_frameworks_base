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

package com.android.systemui.qs.tiles.dialog.shared.model

import android.annotation.WorkerThread
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import android.os.ResultReceiver
import android.os.UserHandle
import android.util.Log
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService
import com.android.systemui.res.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Provide an easier way to connect the troubleshooting service. TODO Move this to
 * SettingsInterfaceLib
 */
class TroubleshootingServiceConnection
@AssistedInject
constructor(@Assisted val receivers: Map<String, ResultReceiver>) : ServiceConnection {
    private var troubleshootingService: ITroubleshootingInfoProviderService? = null
    /** A listener to listen to the service connection state. */
    var serviceConnectionListener: ServiceConnectionListener? = null
    val isServiceConnected = AtomicBoolean(false)

    private var diagnosticUiInfos: Map<String, Bundle> = emptyMap()

    /** Gets the troubleshooting UI content from the service. */
    fun getDiagnosticUiInfos(): Map<String, Bundle> {
        val service = troubleshootingService
        if (service == null || diagnosticUiInfos.isNotEmpty()) {
            return diagnosticUiInfos
        }

        val infoMap = mutableMapOf<String, Bundle>()
        receivers.forEach { (functionType, _) ->
            troubleshootingService?.getDiagnosticUiInfo(functionType)?.let { bundle ->
                infoMap[functionType] = bundle
            }
        }
        diagnosticUiInfos = infoMap

        return diagnosticUiInfos
    }

    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        Log.i(TAG, "onServiceConnected")
        val binder = ITroubleshootingInfoProviderService.Stub.asInterface(service)
        troubleshootingService = binder
        isServiceConnected.set(true)

        initializeServiceCommunication(binder)
    }

    override fun onNullBinding(name: ComponentName?) {
        Log.i(TAG, "onNullBinding: Service $name refused the bind request.")
        isServiceConnected.set(false)
        troubleshootingService = null
        serviceConnectionListener?.onServiceConnectedState(false)
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        Log.i(TAG, "onServiceDisconnected")
        isServiceConnected.set(false)
        troubleshootingService = null
        serviceConnectionListener?.onServiceConnectedState(false)
    }

    private fun initializeServiceCommunication(service: ITroubleshootingInfoProviderService) {
        try {
            receivers.mapValues { (functionType, receiver) ->
                Log.d(TAG, "Registering $functionType")
                service.registerIssueDetectionCallback(functionType, receiver)
            }
            serviceConnectionListener?.onServiceConnectedState(true)
        } catch (e: RemoteException) {
            Log.e(TAG, "Error during service registration", e)
        }
    }

    @WorkerThread
    fun bindService(context: Context, userHandle: UserHandle) {
        val serviceInfo = getTroubleshootingServiceInfo(context)
        if (serviceInfo.isNullOrBlank()) {
            Log.w(TAG, "Service info is empty, cannot bind.")
            return
        }
        if (isServiceConnected.get()) {
            Log.d(TAG, "Already bind.")
            return
        }

        val component = ComponentName.unflattenFromString(serviceInfo)
        val intent =
            Intent(ITroubleshootingInfoProviderService::class.java.name).apply {
                setComponent(component)
            }

        Log.i(TAG, "Binding to service: $component")
        try {
            val success =
                context.bindServiceAsUser(intent, this, Context.BIND_AUTO_CREATE, userHandle)
            if (!success) {
                Log.e(TAG, "Unable to bind to service")
                unbindService(context)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException while binding service", e)
            unbindService(context)
        }
    }

    fun unbindService(context: Context) {
        try {
            troubleshootingService?.let { service: ITroubleshootingInfoProviderService ->
                for ((functionType, receiver) in receivers) {
                    service.unregisterIssueDetectionCallback(functionType, receiver)
                }
            }
        } catch (e: RemoteException) {
            Log.e(TAG, "Error unregistering callbacks", e)
        } finally {
            try {
                Log.i(TAG, "try to unbindService")
                context.unbindService(this)
            } catch (e: IllegalArgumentException) {
                Log.d(TAG, "Service was not registered")
            }
            troubleshootingService = null
            isServiceConnected.set(false)
        }
    }

    private fun getTroubleshootingServiceInfo(context: Context): String? =
        context.resources.getString(R.string.config_connectivity_troubleshooting_service_name)

    @WorkerThread
    fun doesTroubleshootingServiceExists(context: Context, userHandle: UserHandle): Boolean {
        troubleshootingServiceExists?.let {
            return it
        }

        val serviceInfo = getTroubleshootingServiceInfo(context)
        if (serviceInfo.isNullOrBlank()) {
            troubleshootingServiceExists = false
            return false
        }

        val exists =
            runCatching {
                    val componentName =
                        ComponentName.unflattenFromString(serviceInfo) ?: return false
                    val userContext = context.createContextAsUser(userHandle, 0)
                    userContext.packageManager.getServiceInfo(componentName, 0) != null
                }
                .getOrDefault(false)
        Log.i(TAG, "exists : " + exists)

        troubleshootingServiceExists = exists
        return exists
    }

    fun interface ServiceConnectionListener {
        fun onServiceConnectedState(isConnected: Boolean)
    }

    @AssistedFactory
    fun interface Factory {
        fun create(receivers: Map<String, ResultReceiver>): TroubleshootingServiceConnection
    }

    companion object {
        private const val TAG = "TroubleshootSvcConn"
        var troubleshootingServiceExists: Boolean? = null
    }
}
